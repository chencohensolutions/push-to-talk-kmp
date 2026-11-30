// The Zipformer's three graphs on Qualcomm's NPU through QNN directly (2026-11-30, hen: "Qualcomm NPU directly"):
// no onnxruntime, no sherpa-onnx. Loads the context binaries the model download brings (QAIRT 2.40, compiled for
// one chip), runs them with the HTP voted to burst while a push is written out (the default clock is about five
// times slower), and hands Kotlin float and int arrays (QnnTransducer.kt). Tensor handling follows sherpa-onnx's
// QNN code (Apache-2.0, Xiaomi), which this replaces: data types FLOAT_32, FLOAT_16, UFIXED_POINT_16 and INT_32;
// the encoder's states are its inputs other than "x", each fed from its output "new_<name>".

#include <android/log.h>
#include <dlfcn.h>
#include <fcntl.h>
#include <jni.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>

#include <algorithm>
#include <cmath>
#include <cstdarg>
#include <functional>
#include <cstdint>
#include <cstring>
#include <memory>
#include <string>
#include <unordered_map>
#include <vector>

#include "HTP/QnnHtpDevice.h"
#include "HTP/QnnHtpPerfInfrastructure.h"
#include "QnnInterface.h"
#include "System/QnnSystemInterface.h"

#define TAG "QnnTransducer"
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, TAG, __VA_ARGS__)

namespace {

using QnnInterfaceGetProvidersFnType = Qnn_ErrorHandle_t (*)(const QnnInterface_t ***, uint32_t *);
using QnnSystemInterfaceGetProvidersFnType = Qnn_ErrorHandle_t (*)(const QnnSystemInterface_t ***, uint32_t *);

struct Failure {
  std::string message;
};

[[noreturn]] void Fail(const std::string &m) { throw Failure{m}; }

void Check(Qnn_ErrorHandle_t e, const char *what) {
  if (e != QNN_SUCCESS) Fail(std::string(what) + " failed: " + std::to_string(static_cast<uint64_t>(e)));
}

uint16_t ToHalf(float f) {
  uint32_t x;
  std::memcpy(&x, &f, 4);
  uint32_t sign = (x >> 16) & 0x8000;
  int32_t exp = static_cast<int32_t>((x >> 23) & 0xff) - 127 + 15;
  uint32_t mant = x & 0x7fffff;
  if (((x >> 23) & 0xff) == 0xff) return static_cast<uint16_t>(sign | 0x7c00 | (mant ? 0x200 : 0));
  if (exp >= 31) return static_cast<uint16_t>(sign | 0x7c00);
  if (exp <= 0) {
    if (exp < -10) return static_cast<uint16_t>(sign);
    mant |= 0x800000;
    uint32_t shift = static_cast<uint32_t>(14 - exp);
    uint32_t half = mant >> shift;
    uint32_t rest = mant & ((1u << shift) - 1);
    uint32_t mid = 1u << (shift - 1);
    if (rest > mid || (rest == mid && (half & 1))) half++;
    return static_cast<uint16_t>(sign | half);
  }
  uint32_t half = sign | (static_cast<uint32_t>(exp) << 10) | (mant >> 13);
  uint32_t rest = mant & 0x1fff;
  if (rest > 0x1000 || (rest == 0x1000 && (half & 1))) half++;
  return static_cast<uint16_t>(half);
}

float FromHalf(uint16_t h) {
  uint32_t sign = static_cast<uint32_t>(h & 0x8000) << 16;
  uint32_t exp = (h >> 10) & 0x1f;
  uint32_t mant = h & 0x3ff;
  uint32_t x;
  if (exp == 0) {
    if (mant == 0) {
      x = sign;
    } else {
      exp = 127 - 15 + 1;
      while (!(mant & 0x400)) {
        mant <<= 1;
        exp--;
      }
      x = sign | (exp << 23) | ((mant & 0x3ff) << 13);
    }
  } else if (exp == 31) {
    x = sign | 0x7f800000 | (mant << 13);
  } else {
    x = sign | ((exp - 15 + 127) << 23) | (mant << 13);
  }
  float f;
  std::memcpy(&f, &x, 4);
  return f;
}

/** A graph's tensor, its own copy of what the binary describes, and its buffer. */
struct Tensor {
  Qnn_Tensor_t t = QNN_TENSOR_INIT;
  std::string name;
  std::vector<uint32_t> dims;
  std::vector<uint8_t> data;

  Qnn_DataType_t type() const { return t.v1.dataType; }
  size_t count() const {
    size_t n = 1;
    for (auto d : dims) n *= d;
    return n;
  }

  void Put(const float *p, size_t n) {
    if (n != count()) Fail(name + ": " + std::to_string(n) + " values for " + std::to_string(count()));
    switch (type()) {
      case QNN_DATATYPE_FLOAT_32:
        std::memcpy(data.data(), p, n * 4);
        break;
      case QNN_DATATYPE_FLOAT_16: {
        auto *q = reinterpret_cast<uint16_t *>(data.data());
        for (size_t i = 0; i < n; i++) q[i] = ToHalf(p[i]);
        break;
      }
      case QNN_DATATYPE_UFIXED_POINT_16: {
        float scale = t.v1.quantizeParams.scaleOffsetEncoding.scale;
        int32_t offset = t.v1.quantizeParams.scaleOffsetEncoding.offset;
        auto *q = reinterpret_cast<uint16_t *>(data.data());
        for (size_t i = 0; i < n; i++) {
          long v = std::lround(p[i] / scale) - offset;
          q[i] = static_cast<uint16_t>(v < 0 ? 0 : v > 65535 ? 65535 : v);
        }
        break;
      }
      default:
        Fail(name + ": float values for type " + std::to_string(type()));
    }
  }

  void Put(const int32_t *p, size_t n) {
    if (type() != QNN_DATATYPE_INT_32 || n != count()) Fail(name + ": not " + std::to_string(n) + " int32 values");
    std::memcpy(data.data(), p, n * 4);
  }

  void Get(float *p, size_t n) const {
    if (n != count()) Fail(name + ": room for " + std::to_string(n) + " of " + std::to_string(count()));
    switch (type()) {
      case QNN_DATATYPE_FLOAT_32:
        std::memcpy(p, data.data(), n * 4);
        break;
      case QNN_DATATYPE_FLOAT_16: {
        auto *q = reinterpret_cast<const uint16_t *>(data.data());
        for (size_t i = 0; i < n; i++) p[i] = FromHalf(q[i]);
        break;
      }
      case QNN_DATATYPE_UFIXED_POINT_16: {
        float scale = t.v1.quantizeParams.scaleOffsetEncoding.scale;
        int32_t offset = t.v1.quantizeParams.scaleOffsetEncoding.offset;
        auto *q = reinterpret_cast<const uint16_t *>(data.data());
        for (size_t i = 0; i < n; i++) p[i] = (static_cast<int32_t>(q[i]) + offset) * scale;
        break;
      }
      default:
        Fail(name + ": float values of type " + std::to_string(type()));
    }
  }

  /** Zero, whatever the type stores it as. */
  void Zero() {
    if (type() == QNN_DATATYPE_UFIXED_POINT_16) {
      std::vector<float> zeros(count(), 0.f);
      Put(zeros.data(), zeros.size());
    } else {
      std::fill(data.begin(), data.end(), 0);
    }
  }

  static size_t Bytes(Qnn_DataType_t type) {
    switch (type) {
      case QNN_DATATYPE_FLOAT_32:
      case QNN_DATATYPE_INT_32:
      case QNN_DATATYPE_UINT_32:
        return 4;
      case QNN_DATATYPE_FLOAT_16:
      case QNN_DATATYPE_UFIXED_POINT_16:
      case QNN_DATATYPE_INT_16:
      case QNN_DATATYPE_UINT_16:
        return 2;
      case QNN_DATATYPE_INT_64:
      case QNN_DATATYPE_UINT_64:
        return 8;
      default:
        return 1;
    }
  }

  /** From the binary's description (its memory goes away after loading: everything is copied). */
  static std::unique_ptr<Tensor> Of(const Qnn_Tensor_t &src) {
    auto out = std::make_unique<Tensor>();
    out->t = src;
    out->name = src.v1.name;
    out->dims.assign(src.v1.dimensions, src.v1.dimensions + src.v1.rank);
    out->t.v1.name = out->name.c_str();
    out->t.v1.dimensions = out->dims.data();
    if (src.version == QNN_TENSOR_VERSION_2) out->t.v2.isDynamicDimensions = nullptr;
    if (out->t.v1.quantizeParams.quantizationEncoding != QNN_QUANTIZATION_ENCODING_SCALE_OFFSET &&
        out->t.v1.quantizeParams.quantizationEncoding != QNN_QUANTIZATION_ENCODING_UNDEFINED) {
      Fail(out->name + ": a quantization this bridge doesn't read");
    }
    out->data.resize(out->count() * Bytes(out->t.v1.dataType));
    out->t.v1.memType = QNN_TENSORMEMTYPE_RAW;
    out->t.v1.clientBuf.data = out->data.data();
    out->t.v1.clientBuf.dataSize = static_cast<uint32_t>(out->data.size());
    return out;
  }
};

struct Graph {
  Qnn_ContextHandle_t context = nullptr;
  Qnn_GraphHandle_t handle = nullptr;
  std::vector<std::unique_ptr<Tensor>> inputs, outputs;
  std::unordered_map<std::string, Tensor *> byName;

  Tensor &At(const std::string &name) {
    auto it = byName.find(name);
    if (it == byName.end()) Fail("no tensor '" + name + "'");
    return *it->second;
  }
};

class Transducer {
 public:
  Transducer(const std::string &libDir, const std::string &encoder, const std::string &decoder,
             const std::string &joiner) {
    backendLib_ = dlopen((libDir + "/libQnnHtp.so").c_str(), RTLD_NOW | RTLD_LOCAL);
    if (!backendLib_) Fail(std::string("libQnnHtp.so: ") + dlerror());
    systemLib_ = dlopen((libDir + "/libQnnSystem.so").c_str(), RTLD_NOW | RTLD_LOCAL);
    if (!systemLib_) Fail(std::string("libQnnSystem.so: ") + dlerror());

    auto providers = reinterpret_cast<QnnInterfaceGetProvidersFnType>(dlsym(backendLib_, "QnnInterface_getProviders"));
    if (!providers) Fail("no QnnInterface_getProviders");
    const QnnInterface_t **list = nullptr;
    uint32_t n = 0;
    Check(providers(&list, &n), "QnnInterface_getProviders");
    if (!list || n == 0) Fail("no QNN interface");
    qnn_ = list[0]->QNN_INTERFACE_VER_NAME;

    auto sysProviders =
        reinterpret_cast<QnnSystemInterfaceGetProvidersFnType>(dlsym(systemLib_, "QnnSystemInterface_getProviders"));
    if (!sysProviders) Fail("no QnnSystemInterface_getProviders");
    const QnnSystemInterface_t **sysList = nullptr;
    n = 0;
    Check(sysProviders(&sysList, &n), "QnnSystemInterface_getProviders");
    if (!sysList || n == 0) Fail("no QNN system interface");
    system_ = sysList[0]->QNN_SYSTEM_INTERFACE_VER_NAME;

    Check(qnn_.logCreate(Log, QNN_LOG_LEVEL_WARN, &log_), "logCreate");
    Check(qnn_.backendCreate(log_, nullptr, &backend_), "backendCreate");
    Check(qnn_.deviceCreate(log_, nullptr, &device_), "deviceCreate");

    Load(encoder, encoder_);
    Load(decoder, decoder_);
    Load(joiner, joiner_);

    // The encoder: x [1, 80, T] (the features, transposed) or [1, T, 80]; its states, all inputs but x.
    Tensor &x = encoder_.At("x");
    if (x.dims.size() != 3) Fail("x is not [1, ?, ?]");
    xTransposed_ = x.dims[1] == 80;
    chunkFrames_ = static_cast<int>(xTransposed_ ? x.dims[2] : x.dims[1]);
    for (auto &t : encoder_.inputs) {
      if (t->name == "x") continue;
      Tensor &next = encoder_.At("new_" + t->name);
      if (next.data.size() != t->data.size() || next.type() != t->type()) Fail(t->name + ": its next value differs");
      states_.push_back({t.get(), &next});
    }
    Tensor &out = encoder_.At("encoder_out");
    if (out.dims.size() != 3) Fail("encoder_out is not [1, ?, ?]");
    outFrames_ = static_cast<int>(out.dims[1]);
    width_ = static_cast<int>(out.dims[2]);
    if (decoder_.inputs.size() != 1) Fail("the decoder has more than one input");
    contextSize_ = static_cast<int>(decoder_.inputs[0]->count());
    vocab_ = static_cast<int>(joiner_.At("logit").count());
    Reset();
  }

  ~Transducer() {
    Burst(false);
    for (Graph *g : {&encoder_, &decoder_, &joiner_}) {
      if (g->context) qnn_.contextFree(g->context, nullptr);
    }
    if (device_) qnn_.deviceFree(device_);
    if (backend_) qnn_.backendFree(backend_);
    if (log_) qnn_.logFree(log_);
    if (systemLib_) dlclose(systemLib_);
    if (backendLib_) dlclose(backendLib_);
  }

  std::vector<int> Info() const { return {chunkFrames_, outFrames_ * 4, contextSize_, width_, vocab_}; }

  void Reset() {
    for (auto &s : states_) s.input->Zero();
  }

  void Encoder(const float *features, size_t n, float *out, size_t outN) {
    Tensor &x = encoder_.At("x");
    if (xTransposed_) {
      std::vector<float> t(n);
      size_t frames = n / 80;
      for (size_t f = 0; f < frames; f++)
        for (size_t b = 0; b < 80; b++) t[b * frames + f] = features[f * 80 + b];
      x.Put(t.data(), n);
    } else {
      x.Put(features, n);
    }
    Run(encoder_);
    encoder_.At("encoder_out").Get(out, outN);
    for (auto &s : states_) {
      s.input->data.swap(s.output->data);
      Rebind(*s.input);
      Rebind(*s.output);
    }
  }

  void Decoder(const int32_t *context, size_t n, float *out, size_t outN) {
    decoder_.inputs[0]->Put(context, n);
    Run(decoder_);
    decoder_.outputs[0]->Get(out, outN);
  }

  void Joiner(const float *encoder, const float *decoder, size_t width, float *out, size_t outN) {
    joiner_.At("encoder_out").Put(encoder, width);
    joiner_.At("decoder_out").Put(decoder, joiner_.At("decoder_out").count());
    Run(joiner_);
    joiner_.At("logit").Get(out, outN);
  }

  /** The HTP at full clock (DCVS off, sleep off, max voltage corners, short RPC polling) or back to its own. */
  void Burst(bool on) {
    if (!on) {
      if (powerId_ && perf_) perf_->destroyPowerConfigId(powerId_);
      powerId_ = 0;
      return;
    }
    if (powerId_) return;
    QnnDevice_Infrastructure_t infra = nullptr;
    Check(qnn_.deviceGetInfrastructure(&infra), "deviceGetInfrastructure");
    auto *htp = reinterpret_cast<QnnHtpDevice_Infrastructure_t *>(infra);
    if (!htp || htp->infraType != QNN_HTP_DEVICE_INFRASTRUCTURE_TYPE_PERF) Fail("no HTP perf infrastructure");
    perf_ = &htp->perfInfra;
    Check(perf_->createPowerConfigId(0, 0, &powerId_), "createPowerConfigId");

    QnnHtpPerfInfrastructure_PowerConfig_t dcvs;
    std::memset(&dcvs, 0, sizeof(dcvs));
    dcvs.option = QNN_HTP_PERF_INFRASTRUCTURE_POWER_CONFIGOPTION_DCVS_V3;
    auto &v = dcvs.dcvsV3Config;
    v.contextId = powerId_;
    v.setDcvsEnable = 1;
    v.dcvsEnable = 0;
    v.powerMode = QNN_HTP_PERF_INFRASTRUCTURE_POWERMODE_PERFORMANCE_MODE;
    v.setSleepLatency = 1;
    v.sleepLatency = 40;
    v.setSleepDisable = 1;
    v.sleepDisable = 1;
    v.setBusParams = 1;
    v.busVoltageCornerMin = v.busVoltageCornerTarget = v.busVoltageCornerMax = DCVS_VOLTAGE_VCORNER_MAX_VOLTAGE_CORNER;
    v.setCoreParams = 1;
    v.coreVoltageCornerMin = v.coreVoltageCornerTarget = v.coreVoltageCornerMax = DCVS_VOLTAGE_VCORNER_MAX_VOLTAGE_CORNER;

    QnnHtpPerfInfrastructure_PowerConfig_t latency;
    std::memset(&latency, 0, sizeof(latency));
    latency.option = QNN_HTP_PERF_INFRASTRUCTURE_POWER_CONFIGOPTION_RPC_CONTROL_LATENCY;
    latency.rpcControlLatencyConfig = 100;

    QnnHtpPerfInfrastructure_PowerConfig_t polling;
    std::memset(&polling, 0, sizeof(polling));
    polling.option = QNN_HTP_PERF_INFRASTRUCTURE_POWER_CONFIGOPTION_RPC_POLLING_TIME;
    polling.rpcPollingTimeConfig = 9999;

    const QnnHtpPerfInfrastructure_PowerConfig_t *configs[] = {&dcvs, &latency, &polling, nullptr};
    Check(perf_->setPowerConfig(powerId_, configs), "setPowerConfig");
  }

 private:
  struct State {
    Tensor *input;
    Tensor *output;
  };

  static void Log(const char *fmt, QnnLog_Level_t level, uint64_t, va_list args) {
    if (level <= QNN_LOG_LEVEL_WARN) __android_log_vprint(ANDROID_LOG_WARN, TAG, fmt, args);
  }

  static void Rebind(Tensor &t) {
    t.t.v1.clientBuf.data = t.data.data();
    t.t.v1.clientBuf.dataSize = static_cast<uint32_t>(t.data.size());
  }

  void Load(const std::string &path, Graph &graph) {
    int fd = open(path.c_str(), O_RDONLY | O_CLOEXEC);
    if (fd < 0) Fail(path + ": not opened");
    struct stat st {};
    fstat(fd, &st);
    size_t size = static_cast<size_t>(st.st_size);
    void *bytes = mmap(nullptr, size, PROT_READ, MAP_PRIVATE, fd, 0);
    close(fd);
    if (bytes == MAP_FAILED) Fail(path + ": not mapped");
    std::unique_ptr<void, std::function<void(void *)>> mapped(bytes, [size](void *p) { munmap(p, size); });

    QnnSystemContext_Handle_t sys = nullptr;
    Check(system_.systemContextCreate(&sys), "systemContextCreate");
    std::unique_ptr<void, std::function<void(void *)>> sysFree(sys, [this](void *p) {
      system_.systemContextFree(static_cast<QnnSystemContext_Handle_t>(p));
    });
    const QnnSystemContext_BinaryInfo_t *info = nullptr;
    Qnn_ContextBinarySize_t infoSize = 0;
    Check(system_.systemContextGetBinaryInfo(sys, bytes, size, &info, &infoSize), "systemContextGetBinaryInfo");

    uint32_t graphs = 0;
    const QnnSystemContext_GraphInfo_t *list = nullptr;
    switch (info->version) {
      case QNN_SYSTEM_CONTEXT_BINARY_INFO_VERSION_1:
        graphs = info->contextBinaryInfoV1.numGraphs, list = info->contextBinaryInfoV1.graphs;
        break;
      case QNN_SYSTEM_CONTEXT_BINARY_INFO_VERSION_2:
        graphs = info->contextBinaryInfoV2.numGraphs, list = info->contextBinaryInfoV2.graphs;
        break;
      case QNN_SYSTEM_CONTEXT_BINARY_INFO_VERSION_3:
        graphs = info->contextBinaryInfoV3.numGraphs, list = info->contextBinaryInfoV3.graphs;
        break;
      default:
        Fail(path + ": binary info version " + std::to_string(info->version));
    }
    if (graphs < 1 || !list) Fail(path + ": no graph");

    const char *name = nullptr;
    uint32_t nIn = 0, nOut = 0;
    const Qnn_Tensor_t *ins = nullptr, *outs = nullptr;
    const auto &g = list[0];
    switch (g.version) {
      case QNN_SYSTEM_CONTEXT_GRAPH_INFO_VERSION_1:
        name = g.graphInfoV1.graphName, nIn = g.graphInfoV1.numGraphInputs, ins = g.graphInfoV1.graphInputs,
        nOut = g.graphInfoV1.numGraphOutputs, outs = g.graphInfoV1.graphOutputs;
        break;
      case QNN_SYSTEM_CONTEXT_GRAPH_INFO_VERSION_2:
        name = g.graphInfoV2.graphName, nIn = g.graphInfoV2.numGraphInputs, ins = g.graphInfoV2.graphInputs,
        nOut = g.graphInfoV2.numGraphOutputs, outs = g.graphInfoV2.graphOutputs;
        break;
      case QNN_SYSTEM_CONTEXT_GRAPH_INFO_VERSION_3:
        name = g.graphInfoV3.graphName, nIn = g.graphInfoV3.numGraphInputs, ins = g.graphInfoV3.graphInputs,
        nOut = g.graphInfoV3.numGraphOutputs, outs = g.graphInfoV3.graphOutputs;
        break;
      default:
        Fail(path + ": graph info version " + std::to_string(g.version));
    }
    for (uint32_t i = 0; i < nIn; i++) graph.inputs.push_back(Tensor::Of(ins[i]));
    for (uint32_t i = 0; i < nOut; i++) graph.outputs.push_back(Tensor::Of(outs[i]));
    for (auto &t : graph.inputs) graph.byName[t->name] = t.get();
    for (auto &t : graph.outputs) graph.byName[t->name] = t.get();
    std::string graphName = name;

    Check(qnn_.contextCreateFromBinary(backend_, device_, nullptr, bytes, size, &graph.context, nullptr),
          "contextCreateFromBinary");
    Check(qnn_.graphRetrieve(graph.context, graphName.c_str(), &graph.handle), "graphRetrieve");
  }

  void Run(Graph &g) {
    std::vector<Qnn_Tensor_t> in, out;
    for (auto &t : g.inputs) in.push_back(t->t);
    for (auto &t : g.outputs) out.push_back(t->t);
    Check(qnn_.graphExecute(g.handle, in.data(), static_cast<uint32_t>(in.size()), out.data(),
                            static_cast<uint32_t>(out.size()), nullptr, nullptr),
          "graphExecute");
  }

  void *backendLib_ = nullptr;
  void *systemLib_ = nullptr;
  QNN_INTERFACE_VER_TYPE qnn_{};
  QNN_SYSTEM_INTERFACE_VER_TYPE system_{};
  Qnn_LogHandle_t log_ = nullptr;
  Qnn_BackendHandle_t backend_ = nullptr;
  Qnn_DeviceHandle_t device_ = nullptr;
  Graph encoder_, decoder_, joiner_;
  std::vector<State> states_;
  QnnHtpDevice_PerfInfrastructure_t *perf_ = nullptr;
  uint32_t powerId_ = 0;
  bool xTransposed_ = false;
  int chunkFrames_ = 0, outFrames_ = 0, width_ = 0, contextSize_ = 0, vocab_ = 0;
};

void Throw(JNIEnv *env, const std::string &message) {
  LOGW("%s", message.c_str());
  env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), message.c_str());
}

std::string Str(JNIEnv *env, jstring s) {
  const char *c = env->GetStringUTFChars(s, nullptr);
  std::string out(c);
  env->ReleaseStringUTFChars(s, c);
  return out;
}

Transducer *Of(jlong h) { return reinterpret_cast<Transducer *>(h); }

}  // namespace

#define JNI(name) Java_com_chencohen_ptt_speech_QnnTransducer_##name

extern "C" {

JNIEXPORT jlong JNICALL JNI(nativeOpen)(JNIEnv *env, jclass, jstring libDir, jstring encoder, jstring decoder,
                                        jstring joiner) {
  try {
    return reinterpret_cast<jlong>(
        new Transducer(Str(env, libDir), Str(env, encoder), Str(env, decoder), Str(env, joiner)));
  } catch (const Failure &f) {
    Throw(env, f.message);
  } catch (const std::exception &e) {
    Throw(env, e.what());
  }
  return 0;
}

JNIEXPORT jintArray JNICALL JNI(nativeInfo)(JNIEnv *env, jclass, jlong h) {
  auto info = Of(h)->Info();
  jintArray out = env->NewIntArray(static_cast<jsize>(info.size()));
  env->SetIntArrayRegion(out, 0, static_cast<jsize>(info.size()), reinterpret_cast<const jint *>(info.data()));
  return out;
}

JNIEXPORT void JNICALL JNI(nativeReset)(JNIEnv *, jclass, jlong h) { Of(h)->Reset(); }

JNIEXPORT void JNICALL JNI(nativeBurst)(JNIEnv *env, jclass, jlong h, jboolean on) {
  try {
    Of(h)->Burst(on);
  } catch (const Failure &f) {
    // Slower, not broken: the push is still written out.
    LOGW("burst: %s", f.message.c_str());
  }
}

JNIEXPORT void JNICALL JNI(nativeEncoder)(JNIEnv *env, jclass, jlong h, jfloatArray features, jfloatArray out) {
  try {
    std::vector<float> in(env->GetArrayLength(features)), o(env->GetArrayLength(out));
    env->GetFloatArrayRegion(features, 0, static_cast<jsize>(in.size()), in.data());
    Of(h)->Encoder(in.data(), in.size(), o.data(), o.size());
    env->SetFloatArrayRegion(out, 0, static_cast<jsize>(o.size()), o.data());
  } catch (const Failure &f) {
    Throw(env, f.message);
  }
}

JNIEXPORT void JNICALL JNI(nativeDecoder)(JNIEnv *env, jclass, jlong h, jintArray context, jfloatArray out) {
  try {
    std::vector<int32_t> c(env->GetArrayLength(context));
    std::vector<float> o(env->GetArrayLength(out));
    env->GetIntArrayRegion(context, 0, static_cast<jsize>(c.size()), reinterpret_cast<jint *>(c.data()));
    Of(h)->Decoder(c.data(), c.size(), o.data(), o.size());
    env->SetFloatArrayRegion(out, 0, static_cast<jsize>(o.size()), o.data());
  } catch (const Failure &f) {
    Throw(env, f.message);
  }
}

JNIEXPORT void JNICALL JNI(nativeJoiner)(JNIEnv *env, jclass, jlong h, jfloatArray encoder, jint offset,
                                         jint width, jfloatArray decoder, jfloatArray out) {
  try {
    std::vector<float> e(width), d(env->GetArrayLength(decoder)), o(env->GetArrayLength(out));
    env->GetFloatArrayRegion(encoder, offset, width, e.data());
    env->GetFloatArrayRegion(decoder, 0, static_cast<jsize>(d.size()), d.data());
    Of(h)->Joiner(e.data(), d.data(), e.size(), o.data(), o.size());
    env->SetFloatArrayRegion(out, 0, static_cast<jsize>(o.size()), o.data());
  } catch (const Failure &f) {
    Throw(env, f.message);
  }
}

JNIEXPORT void JNICALL JNI(nativeClose)(JNIEnv *, jclass, jlong h) { delete Of(h); }

}  // extern "C"
