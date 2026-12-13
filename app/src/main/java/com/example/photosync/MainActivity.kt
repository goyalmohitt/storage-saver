package com.example.photosync

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.format.Formatter
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme {
                App()
            }
        }
    }
}

private val requiredPermissions: Array<String> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.ACCESS_MEDIA_LOCATION,
        )
    } else {
        arrayOf(
            Manifest.permission.READ_EXTERNAL_STORAGE,
            Manifest.permission.ACCESS_MEDIA_LOCATION,
        )
    }

private fun hasAllPermissions(context: Context): Boolean =
    requiredPermissions.all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

@Composable
private fun App(viewModel: ScanViewModel = viewModel()) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()

    var granted by remember { mutableStateOf(hasAllPermissions(context)) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        granted = hasAllPermissions(context)
    }
    // The user may change the permission in Settings and come back.
    LifecycleResumeEffect(Unit) {
        granted = hasAllPermissions(context)
        onPauseOrDispose { }
    }

    // Hashing pauses when the app goes to the background, so keep the screen on meanwhile.
    val view = LocalView.current
    DisposableEffect(state.scanning) {
        view.keepScreenOn = state.scanning
        onDispose { view.keepScreenOn = false }
    }

    Scaffold { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Photo Sync", style = MaterialTheme.typography.headlineMedium)
            if (granted) {
                IndexSection(
                    state = state,
                    onScan = viewModel::startScan,
                    onCancel = viewModel::cancelScan,
                )
            } else {
                PermissionSection(
                    onRequest = { permissionLauncher.launch(requiredPermissions) },
                    onOpenSettings = {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", context.packageName, null),
                            )
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun PermissionSection(onRequest: () -> Unit, onOpenSettings: () -> Unit) {
    Text(
        "To find photos that are on both phones, this app needs to read every photo and " +
            "video on this phone. Choose \"Allow all\" when asked. Nothing leaves the phone."
    )
    Button(onClick = onRequest, modifier = Modifier.fillMaxWidth()) {
        Text("Allow access to photos and videos")
    }
    OutlinedButton(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) {
        Text("Open app settings")
    }
}

@Composable
private fun IndexSection(state: UiState, onScan: () -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current

    val stats = state.stats
    if (stats == null) {
        Text("Loading…")
    } else {
        Text(
            "Indexed on this phone: ${stats.photos} photos and ${stats.videos} videos, " +
                Formatter.formatFileSize(context, stats.totalBytes) + "."
        )
    }

    val progress = state.progress
    if (state.scanning) {
        if (progress == null || progress.total == 0) {
            Text("Reading the photo library…")
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        } else {
            Text("Checked ${progress.done} of ${progress.total}")
            LinearProgressIndicator(
                progress = { progress.done.toFloat() / progress.total },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Text("Keep the app open. If you stop, the next scan continues from here.")
        OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) {
            Text("Stop")
        }
    } else {
        if (progress != null) {
            Text(
                "Last scan: checked ${progress.done} of ${progress.total}, " +
                    "fingerprinted ${progress.hashed} new or changed."
            )
            if (progress.failed > 0) {
                Text(
                    "${progress.failed} could not be read and are not in the index.",
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        Button(onClick = onScan, modifier = Modifier.fillMaxWidth()) {
            Text("Scan this phone")
        }
    }

    state.error?.let {
        Text("Scan failed: $it", color = MaterialTheme.colorScheme.error)
    }
}
