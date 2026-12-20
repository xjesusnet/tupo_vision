package com.keonyrus.tupovision

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.meta.wearable.dat.core.Wearables
import com.meta.wearable.dat.core.types.Permission
import com.meta.wearable.dat.core.types.PermissionStatus
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val Accent = Color(0xFFDDBAFF)
private val Warning = Color(0xFFFFB454)
private val OverlapColors = darkColorScheme(
    primary = Accent,
    onPrimary = Color(0xFF382056),
    secondary = Color(0xFFFFAFE1),
    background = Color(0xFF1E132B),
    surface = Color(0xFF2A1B39),
    onSurface = Color(0xFFF8EDFF),
    surfaceVariant = Color(0xFF40304C),
    onSurfaceVariant = Color(0xFFDFCCE9),
    outline = Color(0xFFA791B3),
)
private val OverlapBackdrop = Brush.verticalGradient(listOf(Color(0xFF291838), Color(0xFF14101E)))

class MainActivity : ComponentActivity() {

  private val androidPermissions =
      registerForActivityResult(RequestMultiplePermissions()) { Engine.refreshEnvironment() }

  // Camera access on the glasses is granted in the Meta AI app, which this launcher opens.
  private val permissionMutex = Mutex()
  private var permissionContinuation: CancellableContinuation<PermissionStatus>? = null
  private val wearablesPermission =
      registerForActivityResult(Wearables.RequestPermissionContract()) { result ->
        val status = result.getOrDefault(PermissionStatus.Denied)
        permissionContinuation?.resume(status)
        permissionContinuation = null
      }

  private suspend fun requestWearablesPermission(permission: Permission): PermissionStatus =
      permissionMutex.withLock {
        suspendCancellableCoroutine { continuation ->
          permissionContinuation = continuation
          continuation.invokeOnCancellation { permissionContinuation = null }
          wearablesPermission.launch(permission)
        }
      }

  private var autoPreviewArmed = true

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    if (intent.getStringExtra("autostart") != null) handleAutostart(intent)
    else if (Engine.state.value.startInPreview && !Engine.state.value.running) {
      Engine.startPreview(::requestWearablesPermission)
    }
  }

  override fun onStop() {
    super.onStop()
    if (!Engine.state.value.running) autoPreviewArmed = true
  }

  // GlassTap (or MacroDroid) can open us with autostart=preview or autostart=live
  // to go straight into that mode from a glasses tap, no screen taps needed.
  private fun handleAutostart(intent: Intent?) {
    when (intent?.getStringExtra("autostart")) {
      "preview" -> {
        Engine.startPreview(::requestWearablesPermission)
      }
      "live" -> Engine.start(::requestWearablesPermission)
    }
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    handleAutostart(intent)
    if (intent?.getStringExtra("autostart") == null && Engine.state.value.startInPreview) {
      Engine.startPreview(::requestWearablesPermission)
    }
    enableEdgeToEdge()
    androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
        .isAppearanceLightStatusBars = false
    setContent {
      val state by Engine.state.collectAsStateWithLifecycle()
      MaterialTheme(colorScheme = OverlapColors) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
          Screen(
              state = state,
              onGrantPermissions = ::requestAndroidPermissions,
              onInstallMetaAi = ::openMetaAiInStore,
              onRegister = { Engine.register(this) },
              onUnregister = { Engine.unregister(this) },
              onSignIn = { Engine.signIn(this) },
              onStart = { Engine.start(::requestWearablesPermission) },
onPreview = { Engine.startPreview(::requestWearablesPermission) },
              onCameraChange = { Engine.setCameraEnabled(it, ::requestWearablesPermission) },
              onCopyLog = ::copyLog,
              onNotificationAccess = ::openNotificationAccess,
              onGrantToolPermissions = { androidPermissions.launch(it) },
          )
        }
      }
    }
  }

  override fun onResume() {
    super.onResume()
    if (autoPreviewArmed && Engine.state.value.startInPreview && !Engine.state.value.running &&
        intent?.getStringExtra("autostart") == null) {
      autoPreviewArmed = false
      Engine.startPreview(::requestWearablesPermission)
    }
    Engine.setVisibleActivity(this)
    Engine.refreshEnvironment()
  }

  override fun onPause() {
    Engine.setVisibleActivity(null, previous = this)
    super.onPause()
  }

  private fun requestAndroidPermissions() {
    val wanted = ArrayList<String>()
    wanted.addAll(Engine.REQUIRED_PERMISSIONS)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      wanted.add(Manifest.permission.POST_NOTIFICATIONS)
    }
    androidPermissions.launch(wanted.toTypedArray())
  }

  private fun openMetaAiInStore() {
    val page = "details?id=com.facebook.stella"
    try {
      startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://$page")))
    } catch (e: Exception) {
      startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/$page")))
    }
  }

  private fun openNotificationAccess() {
    runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
  }

  private fun copyLog() {
    val clipboard = getSystemService(ClipboardManager::class.java)
    clipboard.setPrimaryClip(ClipData.newPlainText("${getString(R.string.app_name)} log", Engine.logText()))
  }
}

@Composable
private fun Screen(
    state: UiState,
    onGrantPermissions: () -> Unit,
    onInstallMetaAi: () -> Unit,
    onRegister: () -> Unit,
    onUnregister: () -> Unit,
    onSignIn: () -> Unit,
    onStart: () -> Unit,
    onPreview: () -> Unit,
    onCameraChange: (Boolean) -> Unit,
    onCopyLog: () -> Unit,
    onNotificationAccess: () -> Unit,
    onGrantToolPermissions: (Array<String>) -> Unit,
) {
  if (state.previewOnly && state.running) {
    var fullscreen by remember { mutableStateOf(false) }
    val activity = LocalContext.current as? android.app.Activity
    DisposableEffect(fullscreen) {
      val window = activity?.window
      if (window != null) {
        val controller =
            androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
        if (fullscreen) {
          controller.hide(androidx.core.view.WindowInsetsCompat.Type.statusBars())
        } else {
          controller.show(androidx.core.view.WindowInsetsCompat.Type.statusBars())
        }
      }
      onDispose {
        val window2 = activity?.window
        if (window2 != null) {
          androidx.core.view.WindowCompat.getInsetsController(window2, window2.decorView)
              .show(androidx.core.view.WindowInsetsCompat.Type.statusBars())
        }
      }
    }
    val view = LocalView.current
    DisposableEffect(view) {
      view.keepScreenOn = true
      onDispose { view.keepScreenOn = false }
    }
    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .clickable(enabled = fullscreen) { fullscreen = false }
    ) {
      val frame = state.frame
      if (frame != null) {
        Image(
            bitmap = frame.asImageBitmap(),
            contentDescription = "Glasses camera, fullscreen",
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Fit,
        )
      } else {
        Text(
            stringResource(R.string.waiting_video) + " (${state.streamState})",
            color = Color.White,
            modifier = Modifier.align(Alignment.Center),
        )
      }
      val endsAt = state.previewEndsAt
      if (!fullscreen) Text(
          if (endsAt > 0) {
            val left = ((endsAt - System.currentTimeMillis()) / 1000).coerceAtLeast(0)
            stringResource(R.string.auto_stop_in) + " %d:%02d".format(left / 60, left % 60)
          } else stringResource(R.string.no_auto_stop),
          color = Color.White,
          style = MaterialTheme.typography.bodyMedium,
          modifier = Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 56.dp),
      )
      val ctx = LocalContext.current
      if (!fullscreen) Column(
          modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp),
      ) {
        val captureOptions = listOf(0.05f, 0.1f, 0.15f, 0.25f, 0.5f, 1f, 2f, 5f, 10f)
        Text(
            stringResource(R.string.capture_every) + ": " + "%.2f s".format(state.captureIntervalSec),
            color = Color.White,
            style = MaterialTheme.typography.bodySmall,
        )
        Slider(
            value = captureOptions.indexOfFirst { it >= state.captureIntervalSec }
                .coerceAtLeast(0).toFloat(),
            onValueChange = { Engine.setCaptureIntervalSec(captureOptions[it.toInt()]) },
            valueRange = 0f..(captureOptions.size - 1).toFloat(),
            steps = captureOptions.size - 2,
        )
      Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Button(
            onClick = {
              val pkg = state.assistantPkg
              val target =
                  if (pkg == "com.google.android.googlequicksearchbox")
                      "com.google.android.apps.bard"
                  else pkg
              val launch = ctx.packageManager.getLaunchIntentForPackage(target)
              if (launch != null) ctx.startActivity(launch)
            },
            modifier = Modifier.weight(1f).height(56.dp),
        ) { Text(stringResource(R.string.launch_assistant), maxLines = 1, fontSize = 13.sp) }
        OutlinedButton(
            onClick = { fullscreen = true },
            modifier = Modifier.weight(1f).height(56.dp),
        ) { Text(stringResource(R.string.fullscreen), color = Color.White, maxLines = 1, fontSize = 13.sp) }
        Button(
            onClick = { Engine.stop() },
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F)),
            modifier = Modifier.weight(1f).height(56.dp),
        ) { Text(stringResource(R.string.stop_video_big), color = Color.White, maxLines = 1, fontSize = 13.sp) }
      }
      }
    }
    return
  }
  Column(
      modifier =
          Modifier.fillMaxSize()
              .background(OverlapBackdrop)
              .safeDrawingPadding()
              .verticalScroll(rememberScrollState())
              .padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    var showSettings by remember { mutableStateOf(false) }
    var showHelp by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
          if (showSettings) stringResource(R.string.settings_title)
          else stringResource(R.string.app_name),
          style = MaterialTheme.typography.headlineSmall,
      )
      Row {
        TextButton(onClick = { showHelp = true }) {
          Text(stringResource(R.string.help), style = MaterialTheme.typography.titleMedium)
        }
        TextButton(onClick = { showSettings = !showSettings }) {
          Text(
              if (showSettings) stringResource(R.string.back)
              else "\u2699 " + stringResource(R.string.settings_title),
              style = MaterialTheme.typography.headlineSmall,
          )
        }
      }
    }

    val error = state.error
    if (error != null) {
      Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text(error, color = Warning)
          TextButton(onClick = { Engine.clearError() }) { Text(stringResource(R.string.dismiss)) }
        }
      }
    }

    if (showHelp) {
      androidx.compose.material3.AlertDialog(
          onDismissRequest = { showHelp = false },
          title = { Text(stringResource(R.string.help_title)) },
          text = {
            Text(
                stringResource(R.string.help_body),
                modifier = Modifier.fillMaxWidth().height(420.dp)
                    .verticalScroll(rememberScrollState()),
            )
          },
          confirmButton = {
            Button(onClick = { showHelp = false }) { Text("OK") }
          },
          dismissButton = {
            val ctx = LocalContext.current
            TextButton(onClick = {
              ctx.startActivity(
                  Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://www.youtube.com/shorts/v34u_DYSRBM")))
            }) { Text(stringResource(R.string.dev_tutorial)) }
          },
      )
    }
    if (!showSettings) {
      ConversationSection(state, onStart, onPreview, onCameraChange)
      StreamingSection(state)
    } else {
      Text(stringResource(R.string.group_common), style = MaterialTheme.typography.headlineSmall)
      GlassesSection(state, onGrantPermissions, onInstallMetaAi, onRegister, onUnregister)
      Text(stringResource(R.string.group_live_app), style = MaterialTheme.typography.headlineSmall)
      Text(stringResource(R.string.group_live_app_note), style = MaterialTheme.typography.bodySmall)
      Text(stringResource(R.string.group_api), style = MaterialTheme.typography.headlineSmall)
      AssistantSection(state, onGrantToolPermissions)
      Text(stringResource(R.string.group_chatgpt), style = MaterialTheme.typography.headlineSmall)
      ChatGptSection(state, onSignIn)
      SettingsSection(state, onNotificationAccess)
      DebugSection(state, onCopyLog)
    }
  }
}

@Composable
private fun ConversationSection(
    state: UiState,
    onStart: () -> Unit,
    onPreview: () -> Unit,
    onCameraChange: (Boolean) -> Unit,
) {
  val assistantReady = if (state.liveMode) state.geminiKeySet else state.signedIn
  val ready = assistantReady && state.registered && state.permissionsGranted
  Section(stringResource(R.string.sec_preview)) {
    Text(stringResource(R.string.preview_desc), style = MaterialTheme.typography.bodySmall)
    Button(
        onClick = onPreview,
        enabled = !state.running && state.registered && state.permissionsGranted,
        modifier = Modifier.fillMaxWidth().height(64.dp),
    ) {
      Text(stringResource(R.string.open_preview))
    }
    Text(
        stringResource(R.string.stop_after) + " " +
            if (state.previewMinutes == 0) stringResource(R.string.never)
            else "${state.previewMinutes} min",
        style = MaterialTheme.typography.bodySmall,
    )
    val minuteOptions = listOf(0, 1, 2, 3, 5, 10, 15, 30, 60)
    Slider(
        value = minuteOptions.indexOf(state.previewMinutes).coerceAtLeast(0).toFloat(),
        onValueChange = { Engine.setPreviewMinutes(minuteOptions[it.toInt()]) },
        valueRange = 0f..(minuteOptions.size - 1).toFloat(),
        steps = minuteOptions.size - 2,
        enabled = !state.running,
    )
    AssistantPicker(state)
    SettingSwitch(
        title = stringResource(R.string.start_preview),
        subtitle = stringResource(R.string.start_preview_sub),
        checked = state.startInPreview,
        enabled = !state.running,
        onChange = { Engine.setStartInPreview(it) },
    )
    SettingSwitch(
        title = stringResource(R.string.stop_on_leave),
        subtitle = stringResource(R.string.stop_on_leave_sub),
        checked = state.stopPreviewOnLeave,
        enabled = true,
        onChange = { Engine.setStopPreviewOnLeave(it) },
    )
  }
  Section(stringResource(R.string.sec_conversation)) {
    Text(stringResource(R.string.conv_desc), style = MaterialTheme.typography.bodySmall)
    OutlinedButton(
        onClick = { if (state.running) Engine.stop() else onStart() },
        enabled = state.running || ready,
        modifier = Modifier.fillMaxWidth().height(56.dp),
    ) {
      Text(stringResource(if (state.running) R.string.stop_conv else R.string.start_conv))
    }
    SettingSwitch(
        title = stringResource(R.string.glasses_camera),
        subtitle = stringResource(R.string.glasses_camera_sub),
        checked = state.cameraEnabled,
        enabled = !state.running || state.sessionState != "—",
        onChange = onCameraChange,
    )
    if (!ready && !state.running) {
      Text(
          stringResource(R.string.finish_steps),
          style = MaterialTheme.typography.bodySmall,
      )
    }
    Text(state.phase.label, style = MaterialTheme.typography.titleMedium, color = Accent)
    if (state.partial.isNotEmpty()) Text("… ${state.partial}")
    if (state.question.isNotEmpty()) Text("You: ${state.question}")
    if (state.answer.isNotEmpty()) {
      Text((if (state.liveMode) "Gemini: " else "GPT: ") + state.answer)
    }
    val latency = state.latencyMs
    if (latency != null) {
      Text(
          "Time to first sound: %.1f s".format(latency / 1000.0),
          style = MaterialTheme.typography.bodySmall,
      )
    }
    val frame = state.frame
    if (frame != null) {
      Text(
          if (state.liveMode) "What the model sees now:" else "Frame sent with the question:",
          style = MaterialTheme.typography.bodySmall,
      )
      Image(
          bitmap = frame.asImageBitmap(),
          contentDescription = "Frame from the glasses camera",
          modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp),
          contentScale = ContentScale.Fit,
      )
    }
    if (state.running) {
      Text(
          "Session: ${state.sessionState} · stream: ${state.streamState} · " +
              "frame: ${state.frameInfo}",
          style = MaterialTheme.typography.bodySmall,
      )
      Text(
          "One tap on the temple of the glasses pauses, a second tap resumes.",
          style = MaterialTheme.typography.bodySmall,
      )
    }
  }
}

@Composable
private fun AssistantPicker(state: UiState) {
  val ctx = LocalContext.current
  val assistants = remember {
    val intent = Intent(Intent.ACTION_ASSIST)
    val found =
        ctx.packageManager.queryIntentActivities(intent, 0)
            .map { it.activityInfo.packageName to it.loadLabel(ctx.packageManager).toString() }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
    val gemini =
        if (ctx.packageManager.getLaunchIntentForPackage("com.google.android.apps.bard") != null)
            listOf("com.google.android.apps.bard" to "Gemini")
        else emptyList()
    gemini + found.filter { it.first != "com.google.android.apps.bard" }
  }
  var expanded by remember { mutableStateOf(false) }
  val selected = assistants.firstOrNull { it.first == state.assistantPkg }?.second ?: state.assistantPkg
  Text(stringResource(R.string.assistant_to_launch), style = MaterialTheme.typography.bodySmall)
  Box {
    OutlinedButton(onClick = { expanded = true }, enabled = !state.running) { Text(selected) }
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
      assistants.forEach { (pkg, label) ->
        DropdownMenuItem(
            text = { Text(label) },
            onClick = {
              Engine.setAssistantPkg(pkg)
              expanded = false
            },
        )
      }
    }
  }
}

@Composable
private fun StreamingSection(state: UiState) {
  var streaming by remember { mutableStateOf(StreamServer.running) }
  Section(stringResource(R.string.sec_streaming)) {
    Text(stringResource(R.string.streaming_desc), style = MaterialTheme.typography.bodySmall)
    Text(stringResource(R.string.obs_help), style = MaterialTheme.typography.bodySmall)
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(StreamServer.url(), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
      val ctx = LocalContext.current
      OutlinedButton(onClick = {
        val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
        cm?.setPrimaryClip(android.content.ClipData.newPlainText("stream", StreamServer.url()))
      }) { Text(stringResource(R.string.copy_stream_url)) }
    }
    Button(
        onClick = {
          if (streaming) {
            StreamServer.stop()
            streaming = false
          } else {
            StreamServer.start { Engine.state.value.frame }
            streaming = true
          }
        },
        modifier = Modifier.fillMaxWidth().height(56.dp),
    ) {
      Text(stringResource(if (streaming) R.string.stop_stream else R.string.start_stream))
    }
  }
}

@Composable
private fun GlassesSection(
    state: UiState,
    onGrantPermissions: () -> Unit,
    onInstallMetaAi: () -> Unit,
    onRegister: () -> Unit,
    onUnregister: () -> Unit,
) {
  Section(stringResource(R.string.sec_glasses)) {
    StatusLine(state.permissionsGranted, "Permissions: Bluetooth and microphone")
    if (!state.permissionsGranted) {
      OutlinedButton(onClick = onGrantPermissions) { Text(stringResource(R.string.grant_permissions)) }
    }
    StatusLine(state.metaInstalled, "Meta AI app installed")
    if (!state.metaInstalled) {
      OutlinedButton(onClick = onInstallMetaAi) { Text(stringResource(R.string.open_meta_play)) }
    }
    Text(
        "Turn on Developer Mode in Meta AI first, with the glasses on and connected: " +
            "Settings → App info, tap App version five times, switch Developer Mode on, " +
            "Enable. On the same screen tap Install next to Device Access Toolkit if it is " +
            "not installed. If Meta AI says “Error while opening link”, Developer Mode is " +
            "off: switch it off and on again, restart Meta AI and link once more.",
        style = MaterialTheme.typography.bodySmall,
    )
    StatusLine(state.registered, "App linked to the glasses (${state.registration})")
    if (state.registered) {
      StatusLine(state.hasActiveDevice, "Glasses connected (devices: ${state.deviceCount})")
      TextButton(onClick = onUnregister) { Text(stringResource(R.string.unlink)) }
    } else {
      OutlinedButton(onClick = onRegister, enabled = state.permissionsGranted) {
        Text(stringResource(R.string.link_glasses))
      }
    }
  }
}

@Composable
private fun AssistantSection(state: UiState, onGrantToolPermissions: (Array<String>) -> Unit) {
  Section(stringResource(R.string.sec_assistant)) {
    SettingSwitch(
        title = stringResource(R.string.live_voice),
        subtitle =
            "Talk with Gemini in real time. It sees what the glasses see when the camera is on. " +
                "Needs a Gemini API key. Off: GPT on your ChatGPT plan.",
        checked = state.liveMode,
        enabled = !state.running,
        onChange = { Engine.setLiveMode(it) },
    )
    if (state.liveMode) {
      var expanded by remember { mutableStateOf(false) }
      Box {
        OutlinedButton(onClick = { expanded = true }, enabled = !state.running) {
          Text("Model: ${state.geminiModel}")
        }
        DropdownMenu(expanded = expanded && !state.running, onDismissRequest = { expanded = false }) {
          GEMINI_MODELS.forEach { model ->
            DropdownMenuItem(
                text = { Text(model) },
                onClick = {
                  Engine.setGeminiModel(model)
                  expanded = false
                },
            )
          }
        }
      }
      InterpreterSettings(state)
      if (!state.interpreterEnabled) {
        OutlinedButton(
            onClick = {
              onGrantToolPermissions(arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE))
            },
        ) { Text(stringResource(R.string.allow_calling)) }
        OutlinedButton(
            onClick = {
              onGrantToolPermissions(arrayOf(
                  Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION,
              ))
            },
        ) { Text(stringResource(R.string.allow_location)) }
      }
      StatusLine(state.geminiKeySet, "Gemini API key saved on this phone")
      if (state.geminiKeySet) {
        TextButton(onClick = { Engine.clearGeminiKey() }) { Text(stringResource(R.string.delete_key)) }
      } else {
        var draft by remember { mutableStateOf("") }
        OutlinedTextField(
            value = draft,
            onValueChange = { draft = it },
            label = { Text("Key from aistudio.google.com") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            // A password field keeps the key out of keyboard suggestions and learning.
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = {
              Engine.setGeminiKey(draft)
              draft = ""
            },
            enabled = draft.isNotBlank(),
        ) {
          Text(stringResource(R.string.save_key))
        }
        Text(
            "The key is stored encrypted on this phone only and is sent only to Google.",
            style = MaterialTheme.typography.bodySmall,
        )
      }
    }
  }
}

@Composable
private fun InterpreterSettings(state: UiState) {
  SettingSwitch(
      title = stringResource(R.string.interpreter),
      subtitle = stringResource(R.string.interpreter_sub),
      checked = state.interpreterEnabled,
      enabled = !state.running,
      onChange = Engine::setInterpreterEnabled,
  )
  if (state.interpreterEnabled) {
    val first = state.interpreterFirstLanguage
    val second = state.interpreterSecondLanguage
    val autoDetect = state.interpreterToMyLanguageOnly
    SettingSwitch(
        title = "Translate any language into my language",
        subtitle = "Detects the spoken language and plays the translation through the glasses.",
        checked = autoDetect,
        enabled = !state.running,
        onChange = Engine::setInterpreterToMyLanguageOnly,
    )
    InterpreterLanguageMenu("My language", first, second.takeUnless { autoDetect }, !state.running) {
      Engine.setInterpreterLanguages(it, if (it == second) first else second)
    }
    if (autoDetect) {
      SettingSwitch(
          title = "Use phone microphone",
          subtitle = "Prefer the phone mic and play translations through the glasses.",
          checked = state.interpreterPhoneMic,
          enabled = !state.running,
          onChange = Engine::setInterpreterPhoneMic,
      )
    }
    if (!autoDetect) {
      InterpreterLanguageMenu("Other language", second, first, !state.running) {
        Engine.setInterpreterLanguages(first, it)
      }
    }
  }
}

private val InterpreterLanguages =
    listOf("Korean", "English", "Japanese", "Mandarin Chinese", "Spanish", "French", "German", "Vietnamese")

@Composable
private fun InterpreterLanguageMenu(
    label: String,
    selected: String,
    otherLanguage: String?,
    enabled: Boolean,
    onSelect: (String) -> Unit,
) {
  var expanded by remember { mutableStateOf(false) }
  Box {
    OutlinedButton(onClick = { expanded = true }, enabled = enabled) {
      Text("$label: $selected")
    }
    DropdownMenu(expanded = expanded && enabled, onDismissRequest = { expanded = false }) {
      InterpreterLanguages.filter { it != otherLanguage }.forEach { language ->
        DropdownMenuItem(
            text = { Text(language) },
            onClick = {
              onSelect(language)
              expanded = false
            },
        )
      }
    }
  }
}

@Composable
private fun ChatGptSection(state: UiState, onSignIn: () -> Unit) {
  Section("ChatGPT") {
    StatusLine(state.signedIn, "ChatGPT plan connected")
    if (state.signedIn) {
      var expanded by remember { mutableStateOf(false) }
      Box {
        OutlinedButton(onClick = { expanded = true }) { Text("Model: ${state.model}") }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
          state.models.forEach { id ->
            DropdownMenuItem(
                text = { Text(id) },
                onClick = {
                  Engine.setModel(id)
                  expanded = false
                },
            )
          }
        }
      }
      Text(
          "Requests count against your plan limits. Usage per app: chatgpt.com/settings/usage",
          style = MaterialTheme.typography.bodySmall,
      )
      TextButton(onClick = { Engine.signOut() }) { Text(stringResource(R.string.sign_out)) }
    } else {
      Button(onClick = onSignIn) { Text(stringResource(R.string.continue_chatgpt)) }
      if (state.loginInProgress) {
        Text(
            "Waiting for the sign-in in the browser. If the tab was closed, tap the button again.",
            style = MaterialTheme.typography.bodySmall,
        )
      }
      Text(
          "Needs a Go, Plus or Pro plan. On the sign-in screen, allow the app to use your plan.",
          style = MaterialTheme.typography.bodySmall,
      )
    }
  }
}

@Composable
private fun SettingsSection(state: UiState, onNotificationAccess: () -> Unit) {
  Section(stringResource(R.string.sec_experimental)) {
    Text(
        stringResource(R.string.capture_every) + ": " +
            "%.2f s".format(state.captureIntervalSec),
        style = MaterialTheme.typography.bodySmall,
    )
    val captureOptions = listOf(0.05f, 0.1f, 0.15f, 0.25f, 0.5f, 1f, 2f, 5f, 10f)
    Slider(
        value = captureOptions.indexOfFirst { it >= state.captureIntervalSec }
            .coerceAtLeast(0).toFloat(),
        onValueChange = { Engine.setCaptureIntervalSec(captureOptions[it.toInt()]) },
        valueRange = 0f..(captureOptions.size - 1).toFloat(),
        steps = captureOptions.size - 2,
    )
    Text(stringResource(R.string.capture_every_sub), style = MaterialTheme.typography.bodySmall)
  }
  Section(stringResource(R.string.sec_settings)) {
    val ctx = LocalContext.current
    var showImport by remember { mutableStateOf(false) }
    var showConfig by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
      OutlinedButton(onClick = { Engine.resetDefaults() }, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.reset_defaults))
      }
      OutlinedButton(onClick = {
        Engine.saveConfigFile()
        android.widget.Toast.makeText(
                ctx, ctx.getString(R.string.config_saved), android.widget.Toast.LENGTH_LONG)
            .show()
      }) { Text(stringResource(R.string.export_config)) }
      OutlinedButton(onClick = { showConfig = true }) {
        Text(stringResource(R.string.view_config))
      }
      OutlinedButton(onClick = { showImport = true }) {
        Text(stringResource(R.string.import_config))
      }
    }
    if (showConfig) {
      val configText = remember { Engine.savedConfigText() }
      androidx.compose.material3.AlertDialog(
          onDismissRequest = { showConfig = false },
          title = { Text(stringResource(R.string.view_config)) },
          text = {
            Text(
                configText,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxWidth().height(300.dp)
                    .verticalScroll(rememberScrollState()),
            )
          },
          confirmButton = {
            Button(onClick = {
              val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
              cm.setPrimaryClip(
                  android.content.ClipData.newPlainText("Tupo Xvision config", configText))
              android.widget.Toast.makeText(
                      ctx, ctx.getString(R.string.config_copied),
                      android.widget.Toast.LENGTH_SHORT)
                  .show()
            }) { Text(stringResource(R.string.copy_btn)) }
          },
          dismissButton = {
            TextButton(onClick = { showConfig = false }) {
              Text(stringResource(R.string.dismiss))
            }
          },
      )
    }
    if (showImport) {
      androidx.compose.material3.AlertDialog(
          onDismissRequest = { showImport = false },
          title = { Text(stringResource(R.string.import_config)) },
          text = {
            OutlinedTextField(
                value = importText,
                onValueChange = { importText = it },
                label = { Text(stringResource(R.string.import_hint)) },
                modifier = Modifier.fillMaxWidth().height(200.dp),
            )
          },
          confirmButton = {
            Button(onClick = {
              Engine.importConfig(importText)
              showImport = false
            }) { Text(stringResource(R.string.import_btn)) }
          },
          dismissButton = {
            TextButton(onClick = { showImport = false }) {
              Text(stringResource(R.string.dismiss))
            }
          },
      )
    }
    Text(
        "Change these while the conversation is stopped; they apply from the next start.",
        style = MaterialTheme.typography.bodySmall,
    )
    SettingSwitch(
        title = stringResource(R.string.standby),
        subtitle =
            "Start and stop from the glasses. In Meta AI, assign Tap and hold to Music. " +
                "When the music app starts while the phone is locked or its screen is off, " +
                "this app pauses it and toggles the conversation. Music you start with the " +
                "phone in your hand, or that plays through a car or other headphones, is " +
                "left alone. Switch on with the glasses on." +
                if (state.standbyAudio.isNotEmpty()) "\nFollowing: ${state.standbyAudio}" else "",
        checked = state.standby,
        enabled = true,
        onChange = { Engine.setStandby(it) },
    )
    if (!state.mediaAccess) {
      OutlinedButton(onClick = onNotificationAccess) { Text(stringResource(R.string.grant_notif)) }
      Text(
          "Android only lets an app see which music app is playing with this access. Tupo " +
              "Vision reads no notifications. If the switch there is greyed out, open " +
              "Android Settings → Apps → Tupo Xvision → ⋮ → Allow restricted settings first.",
          style = MaterialTheme.typography.bodySmall,
      )
    }
    OutlinedTextField(
        value = state.triggerPackage,
        onValueChange = { Engine.setTriggerPackage(it.trim()) },
        label = { Text("Standby music app (package)") },
        supportingText = { Text("Spotify is com.spotify.music. Change with standby off.") },
        singleLine = true,
        enabled = !state.standby,
        modifier = Modifier.fillMaxWidth(),
    )
    SettingSwitch(
        title = stringResource(R.string.interrupt_voice),
        subtitle =
            "Live voice only. Turn off if the model cuts itself off: " +
                "it then stops listening while it speaks.",
        checked = state.bargeIn,
        enabled = !state.running,
        onChange = { Engine.setBargeIn(it) },
    )
    SettingSwitch(
        title = stringResource(R.string.photo_frame),
        subtitle = stringResource(R.string.photo_frame_sub),
        checked = state.photoMode,
        enabled = !state.running,
        onChange = { Engine.setPhotoMode(it) },
    )
    OutlinedTextField(
        value = state.language,
        onValueChange = { Engine.setLanguage(it.trim()) },
        label = { Text(stringResource(R.string.speech_language)) },
        supportingText = {
          Text("ChatGPT mode only: language tag for recognition and voice, e.g. en-US, ru-RU.")
        },
        singleLine = true,
        enabled = !state.running,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = state.wakeWord,
        onValueChange = { Engine.setWakeWord(it) },
        label = { Text(stringResource(R.string.wake_word)) },
        supportingText = { Text("ChatGPT mode only: answer only phrases that contain this word.") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
  }
}

@Composable
private fun DebugSection(state: UiState, onCopyLog: () -> Unit) {
  val ctx = LocalContext.current
  var debugOn by remember {
    mutableStateOf(
        ctx.getSharedPreferences("debug", android.content.Context.MODE_PRIVATE)
            .getBoolean("debug_on", false))
  }
  Section(stringResource(R.string.sec_debug)) {
    SettingSwitch(
        title = stringResource(R.string.debug_mode),
        subtitle = stringResource(R.string.debug_mode_sub),
        checked = debugOn,
        enabled = true,
        onChange = {
          debugOn = it
          ctx.getSharedPreferences("debug", android.content.Context.MODE_PRIVATE)
              .edit().putBoolean("debug_on", it).apply()
        },
    )
    if (debugOn) {
      Button(onClick = onCopyLog, modifier = Modifier.fillMaxWidth().height(56.dp)) {
        Text(stringResource(R.string.copy_debug))
      }
      LogSection(state, onCopyLog)
    }
  }
}

@Composable
private fun LogSection(state: UiState, onCopyLog: () -> Unit) {
  Section(stringResource(R.string.sec_log)) {
    TextButton(onClick = onCopyLog) { Text(stringResource(R.string.copy_log)) }
    Text(
        state.log.takeLast(60).joinToString("\n"),
        fontFamily = FontFamily.Monospace,
        fontSize = 11.sp,
        lineHeight = 15.sp,
    )
  }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
  Card(modifier = Modifier.fillMaxWidth()) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Text(title, style = MaterialTheme.typography.titleLarge)
      content()
    }
  }
}

@Composable
private fun StatusLine(ok: Boolean, text: String) {
  Text(
      (if (ok) "✓ " else "○ ") + text,
      color = if (ok) Accent else MaterialTheme.colorScheme.onSurfaceVariant,
  )
}

@Composable
private fun SettingSwitch(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
  Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
      Text(title)
      Text(subtitle, style = MaterialTheme.typography.bodySmall)
    }
    Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
  }
}
