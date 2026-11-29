import Foundation
import Network
import Security
import SharedLogic

/// The way LiveKit's signalling reaches the server's `/rtc` (docs/ios.md, "The pipe to /rtc"). The server takes it only
/// from an enrolled phone, and a home server is known by its pinned key or its own CA; LiveKit's SDK opens its own
/// WebSocket and can do neither. So the SDK is pointed at `ws://127.0.0.1:<port>`, and each connection made there is
/// piped, byte for byte and both ways, into a TLS connection to the server that shows this phone's certificate and
/// checks the server as the shared code's own client does (IosServerCheck).
///
/// Only loopback is listened on; the audio itself doesn't come through here (it goes to LiveKit's media ports).
final class RtcPipe {
    private let host: NWEndpoint.Host
    private let port: NWEndpoint.Port
    private let serverCheck: () -> IosServerCheck?
    private let queue = DispatchQueue(label: "com.chencohen.ptt.rtc-pipe")
    private var listener: NWListener?
    private var pairs: [ObjectIdentifier: Pair] = [:]

    /// `url` is the room's address as the shared code gives it (`wss://host:port`); nil when it can't be read.
    init?(url: String, serverCheck: @escaping () -> IosServerCheck?) {
        guard let parts = URLComponents(string: url), let name = parts.host, !name.isEmpty,
              let port = NWEndpoint.Port(rawValue: UInt16(parts.port ?? 443))
        else { return nil }
        // URLComponents gives an IPv6 address without its brackets.
        host = NWEndpoint.Host(name)
        self.port = port
        self.serverCheck = serverCheck
    }

    /// Starts listening; `ready` gets the loopback port (nil when it couldn't listen), on the pipe's queue.
    func start(ready: @escaping (UInt16?) -> Void) {
        let parameters = NWParameters.tcp
        parameters.requiredLocalEndpoint = .hostPort(host: .ipv4(.loopback), port: .any)
        parameters.allowLocalEndpointReuse = true
        guard let listener = try? NWListener(using: parameters) else { return ready(nil) }
        self.listener = listener
        var answered = false
        listener.stateUpdateHandler = { [weak self, weak listener] state in
            switch state {
            case .ready:
                guard !answered else { return }
                answered = true
                ready(listener?.port?.rawValue)
            case .failed, .cancelled:
                if !answered {
                    answered = true
                    ready(nil)
                }
                self?.stop()
            default:
                break
            }
        }
        listener.newConnectionHandler = { [weak self] local in self?.accept(local) }
        listener.start(queue: queue)
    }

    /// Stops listening and closes every connection made through it.
    func stop() {
        queue.async { [self] in
            listener?.cancel()
            listener = nil
            let open = pairs.values
            pairs.removeAll()
            open.forEach { $0.close() }
        }
    }

    private func accept(_ local: NWConnection) {
        // Read anew for each connection: the kept key and CA may have changed since the last one.
        guard let check = serverCheck(), let identity = DeviceKeys.identity(alias: check.identityAlias),
              let secIdentity = sec_identity_create(identity)
        else {
            NSLog("Talk: /rtc pipe: no certificate for this phone")
            local.cancel()
            return
        }
        let tls = NWProtocolTLS.Options()
        let options = tls.securityProtocolOptions
        sec_protocol_options_set_local_identity(options, secIdentity)
        sec_protocol_options_set_min_tls_protocol_version(options, .TLSv12)
        // The SDK speaks HTTP/1.1 (a WebSocket upgrade, and its validate request); the server offers HTTP/2 too.
        sec_protocol_options_add_tls_application_protocol(options, "http/1.1")
        let name = hostName
        sec_protocol_options_set_verify_block(options, { _, secTrust, complete in
            let trust = sec_trust_copy_ref(secTrust).takeRetainedValue()
            complete(Self.trusts(trust, check: check, host: name))
        }, queue)
        let remote = NWConnection(host: host, port: port, using: NWParameters(tls: tls, tcp: .init()))
        let pair = Pair(local: local, remote: remote) { [weak self] pair in
            self?.queue.async { self?.pairs[ObjectIdentifier(pair)] = nil }
        }
        pairs[ObjectIdentifier(pair)] = pair
        pair.start(on: queue)
    }

    private var hostName: String {
        switch host {
        case let .name(name, _): return name
        case let .ipv4(address): return "\(address)"
        case let .ipv6(address): return "\(address)"
        @unknown default: return "\(host)"
        }
    }

    /// The server's chain, by the rules of the shared code's client: with a kept key or CA, a chain that ends at the
    /// server's own CA (for a server, at whatever address), or a certificate with the pinned key; with neither, the
    /// system's roots and the host name.
    private static func trusts(_ trust: SecTrust, check: IosServerCheck, host: String) -> Bool {
        if check.systemDecides {
            guard SecTrustSetPolicies(trust, SecPolicyCreateSSL(true, host as CFString)) == errSecSuccess else { return false }
            return SecTrustEvaluateWithError(trust, nil)
        }
        if !check.cas.isEmpty, ServerTrust.chains(trust, to: check.cas) { return true }
        guard let chain = SecTrustCopyCertificateChain(trust) as? [SecCertificate], let leaf = chain.first else { return false }
        return check.keyMatches(certificateDer: SecCertificateCopyData(leaf) as Data)
    }

    /// One connection of the SDK's and its connection to the server, piped both ways until either ends.
    private final class Pair {
        private let local: NWConnection
        private let remote: NWConnection
        private let closed: (Pair) -> Void
        private var done = false

        init(local: NWConnection, remote: NWConnection, closed: @escaping (Pair) -> Void) {
            self.local = local
            self.remote = remote
            self.closed = closed
        }

        func start(on queue: DispatchQueue) {
            let watch: (NWConnection.State) -> Void = { [weak self] state in
                switch state {
                case .failed, .cancelled: self?.close()
                default: break
                }
            }
            local.stateUpdateHandler = watch
            remote.stateUpdateHandler = { state in
                if case let .failed(error) = state { NSLog("Talk: /rtc pipe: the server's connection failed: %@", "\(error)") }
                watch(state)
            }
            local.start(queue: queue)
            remote.start(queue: queue)
            pump(from: local, to: remote)
            pump(from: remote, to: local)
        }

        private func pump(from source: NWConnection, to sink: NWConnection) {
            source.receive(minimumIncompleteLength: 1, maximumLength: 64 * 1024) { [weak self] data, _, isComplete, error in
                guard let self, !self.done else { return }
                if let data, !data.isEmpty {
                    sink.send(content: data, completion: .contentProcessed { [weak self] sendError in
                        guard let self else { return }
                        if sendError != nil { return self.close() }
                        if isComplete || error != nil { self.close() } else { self.pump(from: source, to: sink) }
                    })
                } else if isComplete || error != nil {
                    self.close()
                } else {
                    self.pump(from: source, to: sink)
                }
            }
        }

        /// Both sides close when either ends.
        func close() {
            guard !done else { return }
            done = true
            local.cancel()
            remote.cancel()
            closed(self)
        }
    }
}
