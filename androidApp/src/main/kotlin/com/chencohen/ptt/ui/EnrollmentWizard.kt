package com.chencohen.ptt.ui

import com.chencohen.ptt.ui.style.LibraryIcons
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.text.style.TextDirection
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chencohen.ptt.R
import com.chencohen.ptt.enrollment.EnrollmentController
import com.chencohen.ptt.enrollment.EnrollmentError
import com.chencohen.ptt.enrollment.EnrollmentState
import com.chencohen.ptt.enrollment.EnrollmentStep
import com.chencohen.ptt.enrollment.InviteField
import com.chencohen.ptt.enrollment.InviteFields
import com.chencohen.ptt.enrollment.KeyProtection
import com.chencohen.ptt.enrollment.PasteResult
import com.chencohen.ptt.enrollment.RegistrationProgress
import com.chencohen.ptt.ui.style.Messages
import com.chencohen.ptt.ui.style.MessageHost
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.navigationBarsPadding
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning

/** Registers this device with the server: enrollment code → hardware key → client certificate. */
@Composable
fun EnrollmentWizard(
    controller: EnrollmentController,
    onOpenApp: () -> Unit,
) {
    val state by controller.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Taken here, not from the context inside the callbacks, so they follow a configuration change.
    val scanFailed = stringResource(R.string.enroll_scan_failed)
    val pasteNothing = stringResource(R.string.enroll_paste_nothing)
    // Enrollment is outside the library, so it hosts its own message bar.
    val messages = remember { Messages() }
    BackHandler(enabled = state.step !is EnrollmentStep.Welcome && state.step !is EnrollmentStep.Enrolled) {
        controller.back()
    }
    Box(Modifier.fillMaxSize()) {
        EnrollmentContent(
            state = state,
            actions = EnrollmentActions(
                start = controller::start,
                back = controller::back,
                updateServerAddress = controller::updateServerAddress,
                updateCode = controller::updateCode,
                updateDeviceName = controller::updateDeviceName,
                checkCode = controller::checkCode,
                // Google's scanner screen, from Play services: it needs no camera permission.
                scan = {
                    val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
                    GmsBarcodeScanning.getClient(context, options).startScan()
                        .addOnSuccessListener { barcode -> barcode.rawValue?.let(controller::openScanned) }
                        .addOnFailureListener { messages.post(scanFailed) }
                },
                // Read only when tapped: Android lets a focused app read the clipboard and says so in its own note.
                paste = {
                    if (controller.openPasted(pastedText(context)) == PasteResult.NOTHING) {
                        messages.post(pasteNothing)
                    }
                },
                register = controller::register,
                openApp = onOpenApp,
                updateEmail = controller::updateEmail,
                updatePasscode = controller::updatePasscode,
                updateDisplayName = controller::updateDisplayName,
                registerWithInvite = controller::registerWithInvite,
                requestSignIn = controller::requestSignIn,
                // The mail app's inbox (Gmail on most phones), where the sign-in link is.
                openMail = {
                    val inbox = android.content.Intent.makeMainSelectorActivity(android.content.Intent.ACTION_MAIN, android.content.Intent.CATEGORY_APP_EMAIL)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(inbox) }
                },
            ),
        )
        MessageHost(messages, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding().padding(bottom = 96.dp))
    }
}

internal class EnrollmentActions(
    val start: () -> Unit = {},
    val back: () -> Unit = {},
    val updateServerAddress: (String) -> Unit = {},
    val updateCode: (String) -> Unit = {},
    val updateDeviceName: (String) -> Unit = {},
    val checkCode: () -> Unit = {},
    val scan: () -> Unit = {},
    val paste: () -> Unit = {},
    val register: () -> Unit = {},
    val openApp: () -> Unit = {},
    val updateEmail: (String) -> Unit = {},
    val updatePasscode: (String) -> Unit = {},
    val updateDisplayName: (String) -> Unit = {},
    val registerWithInvite: () -> Unit = {},
    val requestSignIn: () -> Unit = {},
    val openMail: () -> Unit = {},
)

@Composable
internal fun EnrollmentContent(state: EnrollmentState, actions: EnrollmentActions) {
    Scaffold { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding(),
        ) {
            when (val step = state.step) {
                EnrollmentStep.Welcome -> WelcomeStep(actions)
                is EnrollmentStep.EnterCode -> EnterCodeStep(state, step, actions)
                is EnrollmentStep.Confirm -> ConfirmStep(state, step, actions)
                is EnrollmentStep.InviteCode -> InviteCodeStep(state, step, actions)
                is EnrollmentStep.WelcomeBack -> WelcomeBackStep(state, step, actions)
                is EnrollmentStep.Registering -> RegisteringStep(state, step, actions)
                is EnrollmentStep.Enrolled -> EnrolledStep(state, step, actions)
                is EnrollmentStep.Failed -> FailedStep(state, step, actions)
            }
        }
    }
}

@Composable
private fun ColumnScope.WelcomeStep(actions: EnrollmentActions) {
    // Talk opened without an invite (2026-12-06, hen): family words, the invite's two doors, and a code for admins.
    StepBody(horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(72.dp))
        AppIcon(Modifier.size(104.dp))
        Title(stringResource(R.string.welcome_title), Modifier.padding(top = 28.dp), TextAlign.Center)
        Body(stringResource(R.string.welcome_body), Modifier.padding(top = 12.dp), TextAlign.Center)
    }
    BottomActions {
        com.chencohen.ptt.ui.style.PrimaryButton(
            stringResource(R.string.welcome_paste), actions.paste,
            Modifier.fillMaxWidth().height(56.dp).testTag("welcome_paste"), icon = LibraryIcons.Paste,
        )
        com.chencohen.ptt.ui.style.SecondaryButton(
            stringResource(R.string.welcome_scan), actions.scan,
            Modifier.fillMaxWidth().heightIn(min = 56.dp), icon = LibraryIcons.QrCode,
        )
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.welcome_code_question), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = actions.start, modifier = Modifier.testTag("welcome_code")) { Text(stringResource(R.string.welcome_code)) }
        }
    }
}

/** The launcher icon, its two layers on a rounded tile (an adaptive icon can't be drawn as one painter). */
@Composable
private fun AppIcon(modifier: Modifier) {
    Box(modifier.clip(RoundedCornerShape(26)), contentAlignment = Alignment.Center) {
        androidx.compose.foundation.Image(painterResource(R.drawable.ic_launcher_background), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        androidx.compose.foundation.Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.matchParentSize().scale(1.5f), contentScale = ContentScale.Crop)
    }
}

@Composable
private fun ColumnScope.EnterCodeStep(state: EnrollmentState, step: EnrollmentStep.EnterCode, actions: EnrollmentActions) {
    // Set up with a code (2026-12-06, hen): scan or paste first; the address and code fields only when asked for,
    // and no server command on a phone.
    var typing by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(state.code.isNotEmpty() || step.error != null) }
    WizardHeader(stepNumber = 1, label = R.string.enroll_step_connect, onBack = actions.back)
    StepBody {
        Title(stringResource(R.string.enroll_code_title), Modifier.padding(top = 24.dp))
        Body(stringResource(R.string.enroll_code_body), Modifier.padding(top = 8.dp))
        Column(Modifier.fillMaxWidth().padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            com.chencohen.ptt.ui.style.PrimaryButton(stringResource(R.string.enroll_scan), actions.scan, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = !step.checking, icon = LibraryIcons.QrCode)
            com.chencohen.ptt.ui.style.SecondaryButton(stringResource(R.string.enroll_paste), actions.paste, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = !step.checking, icon = LibraryIcons.Paste)
        }
        if (!typing) {
            TextButton(onClick = { typing = true }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) { Text(stringResource(R.string.enroll_type_it)) }
            return@StepBody
        }
        OutlinedTextField(
            value = state.serverAddress,
            onValueChange = actions.updateServerAddress,
            label = { Text(stringResource(R.string.enroll_server_address)) },
            supportingText = { Text(stringResource(R.string.enroll_server_address_help)) },
            isError = step.error == EnrollmentError.MissingServerAddress,
            singleLine = true,
            enabled = !step.checking,
            textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
        )
        val codeError = step.error?.takeIf { it != EnrollmentError.MissingServerAddress }
        OutlinedTextField(
            value = state.code,
            onValueChange = actions.updateCode,
            label = { Text(stringResource(R.string.enroll_code)) },
            supportingText = { Text(codeError?.let { errorMessage(it) } ?: stringResource(R.string.enroll_code_help)) },
            isError = codeError != null,
            singleLine = true,
            enabled = !step.checking,
            textStyle = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Monospace, letterSpacing = 3.sp, textDirection = TextDirection.Ltr),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Characters,
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Ascii,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { actions.checkCode() }),
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        )
    }
    if (typing) {
        BottomActions {
            PrimaryButton(stringResource(R.string.enroll_continue), onClick = actions.checkCode, loading = step.checking)
        }
    }
}

@Composable
private fun ColumnScope.ConfirmStep(state: EnrollmentState, step: EnrollmentStep.Confirm, actions: EnrollmentActions) {
    WizardHeader(stepNumber = 2, label = R.string.enroll_step_confirm, onBack = actions.back)
    StepBody {
        Title(stringResource(R.string.enroll_confirm_title), Modifier.padding(top = 24.dp))
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = com.chencohen.ptt.ui.style.LibraryShapes.Card,
            modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
        ) {
            Column {
                DetailRow(LibraryIcons.Server, stringResource(R.string.enroll_server), state.serverAddress.removePrefix("https://"),
                    state.serverId?.let { stringResource(R.string.enroll_server_verified_id, shortServerId(it)) }
                        ?: stringResource(R.string.enroll_server_verified))
                HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                DetailRow(LibraryIcons.Person, stringResource(R.string.enroll_account), step.user,
                    stringResource(R.string.enroll_code_expires, state.code.uppercase(), step.minutesLeft), highlight = false)
            }
        }
        OutlinedTextField(
            value = state.deviceName,
            onValueChange = actions.updateDeviceName,
            label = { Text(stringResource(R.string.enroll_device_name)) },
            supportingText = { Text(stringResource(R.string.enroll_device_name_help)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth().padding(top = 28.dp),
        )
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            shape = com.chencohen.ptt.ui.style.LibraryShapes.Tile,
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
        ) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(LibraryIcons.Lock, contentDescription = null, modifier = Modifier.size(20.dp))
                Text(stringResource(R.string.enroll_key_notice), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    BottomActions {
        PrimaryButton(stringResource(R.string.enroll_register), onClick = actions.register)
    }
}

/** Who an invite is from, as the invite screens say it: "Hen Cohen (hen)", or the user name alone. */
private fun inviterName(state: EnrollmentState): String {
    val invite = state.invite ?: return ""
    return invite.inviterDisplayName?.let { "$it (${invite.inviter})" } ?: invite.inviter
}

/** Which field an invite's problem is said under on the invite screen (InviteFields, shared); any other error under the code. */
private fun fieldOf(error: EnrollmentError?): InviteField? = InviteFields.of(error)

/**
 * The invite screen (docs/screens/enrollment.md, "Joining by an invite"): the passcode the inviter sent with the
 * link, the invite's email (fixed) or the friend's own (optional), their name and the device's.
 */
@Composable
private fun ColumnScope.InviteCodeStep(state: EnrollmentState, step: EnrollmentStep.InviteCode, actions: EnrollmentActions) {
    // One screen (2026-12-06, hen): who invited you, your name (from the invite), the email the inviter gave (fixed),
    // how Talk should refer to you, and Join. The code comes in the link; its field shows only for an older link
    // without it, or when it was wrong. The device name is the phone's model.
    val invite = state.invite
    val field = fieldOf(step.error)
    val needsCode = state.passcode.length != 6 || field == InviteField.CODE
    Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = actions.back) { Icon(LibraryIcons.ArrowBack, contentDescription = stringResource(R.string.enroll_back)) }
    }
    StepBody(horizontalAlignment = Alignment.CenterHorizontally) {
        com.chencohen.ptt.ui.contacts.Avatar(invite?.inviter.orEmpty(), 88.dp, invite?.inviterDisplayName ?: invite?.inviter.orEmpty())
        Title(stringResource(R.string.join_title, invite?.inviterDisplayName ?: invite?.inviter.orEmpty()), Modifier.padding(top = 20.dp), TextAlign.Center)
        Body(stringResource(R.string.join_body), Modifier.padding(top = 8.dp), TextAlign.Center)
        Column(Modifier.fillMaxWidth().padding(top = 24.dp)) {
            OutlinedTextField(
                value = state.displayName,
                onValueChange = actions.updateDisplayName,
                label = { Text(stringResource(R.string.invite_name)) },
                supportingText = {
                    Text(step.error?.takeIf { field == InviteField.DISPLAY_NAME }?.let { errorMessage(it) } ?: stringResource(R.string.join_name_help))
                },
                isError = field == InviteField.DISPLAY_NAME,
                singleLine = true,
                enabled = !step.checking,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { actions.registerWithInvite() }),
                modifier = Modifier.fillMaxWidth().testTag("join_name"),
            )
            val bound = invite?.email
            if (bound != null) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = com.chencohen.ptt.ui.style.LibraryShapes.Card,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                ) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Text(stringResource(R.string.join_as), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(bound, style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr))
                        step.error?.takeIf { field == InviteField.EMAIL }?.let {
                            Text(errorMessage(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            } else {
                // An older invite for anyone: the friend's own email, optional.
                OutlinedTextField(
                    value = state.email,
                    onValueChange = actions.updateEmail,
                    label = { Text(stringResource(R.string.invite_email_optional)) },
                    supportingText = { Text(step.error?.takeIf { field == InviteField.EMAIL }?.let { errorMessage(it) } ?: stringResource(R.string.invite_email_help)) },
                    isError = field == InviteField.EMAIL,
                    singleLine = true,
                    enabled = !step.checking,
                    textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                )
            }
            if (needsCode) {
                OutlinedTextField(
                    value = state.passcode,
                    onValueChange = actions.updatePasscode,
                    label = { Text(stringResource(R.string.invite_code)) },
                    supportingText = {
                        Text(step.error?.takeIf { field == InviteField.CODE }?.let { errorMessage(it) } ?: stringResource(R.string.invite_code_body, invite?.inviter.orEmpty()))
                    },
                    isError = field == InviteField.CODE,
                    singleLine = true,
                    enabled = !step.checking,
                    textStyle = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Monospace, letterSpacing = 6.sp, textDirection = TextDirection.Ltr),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            }
            // How Talk should refer to them (2026-11-23, hen; asked here again 2026-12-06): "Not set" by default.
            val wizardContext = LocalContext.current
            var gender by remember { androidx.compose.runtime.mutableIntStateOf(0) }
            Text(stringResource(R.string.profile_gender_title), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 16.dp, bottom = 6.dp))
            com.chencohen.ptt.ui.settings.GenderChoice(gender, { g ->
                gender = g
                com.chencohen.ptt.ui.settings.GenderAsked.saveEarly(wizardContext, g)
            })
            step.error?.takeIf { field == null }?.let {
                Text(errorMessage(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp))
            }
        }
    }
    BottomActions {
        PrimaryButton(stringResource(R.string.join_button), onClick = actions.registerWithInvite, loading = step.checking)
    }
}

/**
 * Signing back in by a friend's invite (2026-12-06, hen; docs/screens/enrollment.md, "Signing back in"): the invite's
 * email has an account, so "Welcome back, Dana", and a sign-in link mailed to that email, which opens only on this
 * phone. Open my email and Send it again; the code's field only for an older link without it.
 */
@Composable
private fun ColumnScope.WelcomeBackStep(state: EnrollmentState, step: EnrollmentStep.WelcomeBack, actions: EnrollmentActions) {
    val invite = state.invite
    val account = invite?.account.orEmpty()
    val inviter = invite?.inviterDisplayName ?: invite?.inviter.orEmpty()
    val needsCode = state.passcode.length != 6 || (step.error as? EnrollmentError.Invite)?.problem == com.chencohen.ptt.enrollment.InviteProblem.WRONG_PASSCODE
    Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = actions.back) { Icon(LibraryIcons.ArrowBack, contentDescription = stringResource(R.string.enroll_back)) }
    }
    StepBody(horizontalAlignment = Alignment.CenterHorizontally) {
        com.chencohen.ptt.ui.contacts.Avatar(account, 88.dp, account)
        Title(stringResource(R.string.welcome_back_title, account), Modifier.padding(top = 20.dp).testTag("welcome_back"), TextAlign.Center)
        val sentTo = step.sentTo
        when {
            step.sending -> Body(stringResource(R.string.welcome_back_sending), Modifier.padding(top = 8.dp), TextAlign.Center)
            sentTo != null -> {
                Body(stringResource(R.string.welcome_back_sent, inviter), Modifier.padding(top = 8.dp), TextAlign.Center)
                Text(
                    sentTo,
                    style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Ltr),
                    modifier = Modifier.padding(top = 8.dp).testTag("welcome_back_sent_to"),
                    textAlign = TextAlign.Center,
                )
                Body(stringResource(R.string.welcome_back_open_here), Modifier.padding(top = 8.dp), TextAlign.Center)
            }
            else -> Body(stringResource(R.string.welcome_back_ask, inviter), Modifier.padding(top = 8.dp), TextAlign.Center)
        }
        if (needsCode && sentTo == null) {
            OutlinedTextField(
                value = state.passcode,
                onValueChange = actions.updatePasscode,
                label = { Text(stringResource(R.string.invite_code)) },
                singleLine = true,
                enabled = !step.sending,
                textStyle = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Monospace, letterSpacing = 6.sp, textDirection = TextDirection.Ltr),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { actions.requestSignIn() }),
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
            )
        }
        step.error?.let {
            Text(errorMessage(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp), textAlign = TextAlign.Center)
        }
        if (sentTo != null) {
            Text(
                stringResource(R.string.welcome_back_not_yours, inviter),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 20.dp),
                textAlign = TextAlign.Center,
            )
        }
    }
    BottomActions {
        if (step.sentTo != null) {
            com.chencohen.ptt.ui.style.PrimaryButton(
                stringResource(R.string.welcome_back_open_mail), actions.openMail,
                Modifier.fillMaxWidth().height(56.dp).testTag("welcome_back_open_mail"),
            )
            com.chencohen.ptt.ui.style.SecondaryButton(
                stringResource(R.string.welcome_back_send_again), actions.requestSignIn,
                Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("welcome_back_send_again"), enabled = !step.sending,
            )
        } else {
            PrimaryButton(stringResource(R.string.welcome_back_send), onClick = actions.requestSignIn, loading = step.sending)
        }
    }
}

@Composable
private fun ColumnScope.RegisteringStep(state: EnrollmentState, step: EnrollmentStep.Registering, actions: EnrollmentActions) {
    // "Setting up Talk…" (2026-12-06, hen): the icon's animation and one calm line; the key, the certificate request
    // and the connection test still run in this order (RegistrationProgress), quietly.
    SettingUp()
    BottomActions {
        TextButton(onClick = actions.back, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Text(stringResource(R.string.enroll_cancel))
        }
    }
}

@Composable
private fun ColumnScope.SettingUp() {
    Column(
        Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        val title = stringResource(R.string.setting_up_title)
        SettingUpAnimation(Modifier.size(168.dp).testTag("setting_up"), title)
        Title(title, Modifier.padding(top = 32.dp), TextAlign.Center)
        Body(stringResource(R.string.setting_up_body), Modifier.padding(top = 8.dp), TextAlign.Center)
    }
}

@Composable
private fun ColumnScope.EnrolledStep(state: EnrollmentState, step: EnrollmentStep.Enrolled, actions: EnrollmentActions) {
    // No summary table any more (2026-12-06, hen): straight on to Get ready to talk over home. The server, device
    // number and certificate are in Settings.
    val context = LocalContext.current
    androidx.compose.runtime.LaunchedEffect(step) {
        com.chencohen.ptt.ui.onboarding.GetReady.begin(context, state.invite?.inviter, state.invite?.inviterDisplayName)
        actions.openApp()
    }
    SettingUp()
}

@Composable
private fun ColumnScope.FailedStep(state: EnrollmentState, step: EnrollmentStep.Failed, actions: EnrollmentActions) {
    StepBody {
        Spacer(Modifier.height(64.dp))
        Badge(LibraryIcons.Error, MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
        val title = if (step.error == EnrollmentError.InvalidCode) R.string.enroll_failed_code_title else R.string.enroll_failed_title
        Title(stringResource(title), Modifier.padding(top = 28.dp))
        if (state.invite != null) {
            Body(errorMessage(step.error), Modifier.padding(top = 12.dp))
            Body(stringResource(R.string.invite_failed_ask, state.invite!!.inviter), Modifier.padding(top = 12.dp))
            return@StepBody
        }
        Body(
            if (step.error == EnrollmentError.InvalidCode) {
                stringResource(R.string.enroll_failed_code_body, state.code.uppercase())
            } else {
                errorMessage(step.error)
            },
            Modifier.padding(top = 12.dp),
        )
        // Who to ask, not what to run (2026-12-06, hen: no terminal command on a phone).
        Body(stringResource(R.string.enroll_failed_ask), Modifier.padding(top = 12.dp))
        Text(
            stringResource(R.string.enroll_failed_key_deleted),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 16.dp, start = 4.dp),
        )
    }
    BottomActions {
        PrimaryButton(stringResource(if (state.invite != null) R.string.enroll_back else R.string.enroll_new_code), onClick = actions.back)
    }
}

@Composable
private fun errorMessage(error: EnrollmentError): String = when (error) {
    EnrollmentError.MissingServerAddress -> stringResource(R.string.enroll_error_missing_address)
    EnrollmentError.MissingCode -> stringResource(R.string.enroll_error_missing_code)
    EnrollmentError.ContactCode -> stringResource(R.string.enroll_error_contact_code)
    EnrollmentError.InvalidCode -> stringResource(R.string.enroll_error_invalid_code)
    EnrollmentError.RateLimited -> stringResource(R.string.enroll_error_rate_limited)
    EnrollmentError.RequestRejected -> stringResource(R.string.enroll_error_request_rejected)
    is EnrollmentError.Unreachable -> stringResource(R.string.enroll_error_unreachable, error.message)
    is EnrollmentError.KeyStoreFailed -> stringResource(R.string.enroll_error_key_store, error.message)
    is EnrollmentError.ConnectionTestFailed -> stringResource(R.string.enroll_error_connection_test, error.message)
    is EnrollmentError.Invite -> stringResource(
        when (error.problem) {
            com.chencohen.ptt.enrollment.InviteProblem.INVALID_INVITE -> R.string.invite_error_invalid
            com.chencohen.ptt.enrollment.InviteProblem.INVALID_EMAIL -> R.string.invite_error_email
            com.chencohen.ptt.enrollment.InviteProblem.EMAIL_MISMATCH -> R.string.invite_error_mismatch
            com.chencohen.ptt.enrollment.InviteProblem.EMAIL_TAKEN -> R.string.invite_error_taken
            com.chencohen.ptt.enrollment.InviteProblem.WRONG_PASSCODE -> R.string.invite_error_code
            com.chencohen.ptt.enrollment.InviteProblem.MISSING_NAME -> R.string.invite_error_name
            com.chencohen.ptt.enrollment.InviteProblem.RATE_LIMITED -> R.string.invite_error_rate_limited
            com.chencohen.ptt.enrollment.InviteProblem.NO_MAIL -> R.string.invite_error_no_mail
            com.chencohen.ptt.enrollment.InviteProblem.OTHER_PHONE -> R.string.invite_error_other_phone
            com.chencohen.ptt.enrollment.InviteProblem.SIGN_IN_LINK_OLD -> R.string.invite_error_sign_in_old
        },
    )
}


// --- Building blocks ----------------------------------------------------------

@Composable
private fun ColumnScope.StepBody(
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
        horizontalAlignment = horizontalAlignment,
        content = content,
    )
}

@Composable
private fun BottomActions(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        content = content,
    )
}

@Composable
private fun WizardHeader(stepNumber: Int, label: Int, onBack: (() -> Unit)?) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().height(64.dp).padding(start = if (onBack == null) 24.dp else 4.dp),
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(LibraryIcons.ArrowBack, contentDescription = stringResource(R.string.enroll_back))
            }
        }
        Text(
            stringResource(R.string.enroll_step_of, stepNumber, stringResource(label)),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    Row(Modifier.padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(3) { index ->
            Box(
                Modifier
                    .weight(1f)
                    .height(4.dp)
                    .background(
                        if (index < stepNumber) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        RoundedCornerShape(2.dp),
                    )
            )
        }
    }
}

@Composable
private fun Title(text: String, modifier: Modifier = Modifier, textAlign: TextAlign? = null) {
    Text(text, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, textAlign = textAlign, modifier = modifier)
}

@Composable
private fun Body(text: String, modifier: Modifier = Modifier, textAlign: TextAlign? = null) {
    Text(
        text,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = textAlign,
        modifier = modifier,
    )
}

@Composable
private fun Badge(icon: ImageVector, container: Color, content: Color) {
    Box(Modifier.size(88.dp).background(container, RoundedCornerShape(28.dp)), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(44.dp))
    }
}

@Composable
private fun PrimaryButton(text: String, onClick: () -> Unit, loading: Boolean = false) =
    com.chencohen.ptt.ui.style.PrimaryButton(text, onClick, Modifier.fillMaxWidth().height(56.dp), enabled = !loading, busy = loading)

@Composable
private fun DetailRow(icon: ImageVector, label: String, value: String, detail: String, highlight: Boolean = true) {
    Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(40.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(20.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleMedium)
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun ConfirmPreview() {
    TalkTheme {
        EnrollmentContent(
            state = EnrollmentState("https://192.168.50.2:56400", "K7QM-4XPD", "Pixel 9 Pro", EnrollmentStep.Confirm("hen", 8)),
            actions = EnrollmentActions(),
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun RegisteringPreview() {
    TalkTheme {
        EnrollmentContent(
            state = EnrollmentState("https://192.168.50.2:56400", "K7QM-4XPD", "Pixel 9 Pro", EnrollmentStep.Registering(RegistrationProgress.SENDING_REQUEST)),
            actions = EnrollmentActions(),
        )
    }
}

/** The first two groups of a server id, "T6DNBAM-IJR6WLU-…" (InviteFields, shared). */
internal fun shortServerId(id: String): String = InviteFields.shortServerId(id)

/** The clipboard's text, "" when it holds none. Read only when the user taps Paste (Android notes that it was read). */
internal fun pastedText(context: Context): String {
    val clip = context.getSystemService(ClipboardManager::class.java)?.primaryClip ?: return ""
    return if (clip.itemCount > 0) clip.getItemAt(0).coerceToText(context)?.toString().orEmpty() else ""
}
