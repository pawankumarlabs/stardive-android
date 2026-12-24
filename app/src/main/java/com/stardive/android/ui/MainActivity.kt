package com.stardive.android.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.stardive.android.data.KeyProvider
import com.stardive.android.data.SessionController
import com.stardive.android.ui.theme.StardiveBackground
import com.stardive.android.ui.theme.StardiveTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val controller = SessionController.get(this)

        setContent {
            StardiveTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = StardiveBackground) {
                    val context = LocalContext.current
                    val navController = rememberNavController()

                    val mirrorLauncher = rememberLauncherForActivityResult(
                        ActivityResultContracts.StartActivityForResult()
                    ) { result ->
                        val data = result.data
                        if (result.resultCode == Activity.RESULT_OK && data != null) {
                            controller.startAsync(result.resultCode, data)
                        } else {
                            // User declined live screen mirroring; still start gracefully with fallback
                            controller.startAsync()
                        }
                    }

                    fun launchMirrorOrStart() {
                        if (controller.mirrorEnabled.value &&
                            controller.accessibilityConnected.value &&
                            controller.hasOpenRouterKey()
                        ) {
                            val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                            mirrorLauncher.launch(mpm.createScreenCaptureIntent())
                        } else {
                            controller.startAsync()
                        }
                    }

                    val permissionLauncher = rememberLauncherForActivityResult(
                        ActivityResultContracts.RequestMultiplePermissions()
                    ) { results ->
                        if (results[Manifest.permission.RECORD_AUDIO] == true) {
                            launchMirrorOrStart()
                        }
                    }

                    fun startWithPermissions() {
                        val needed = mutableListOf<String>()
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
                            != PackageManager.PERMISSION_GRANTED
                        ) {
                            needed.add(Manifest.permission.RECORD_AUDIO)
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                            != PackageManager.PERMISSION_GRANTED
                        ) {
                            needed.add(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        if (needed.isNotEmpty()) {
                            permissionLauncher.launch(needed.toTypedArray())
                        } else {
                            launchMirrorOrStart()
                        }
                    }

                    NavHost(navController = navController, startDestination = "main") {
                        composable("main") {
                            MainScreen(
                                controller = controller,
                                onOpenSettings = { navController.navigate("settings") },
                                onOpenLogs = { navController.navigate("taps") },
                                onOpenActionPicker = { navController.navigate("actions") },
                                onTalkClicked = { startWithPermissions() },
                            )
                        }
                        composable("settings") {
                            SettingsScreen(
                                controller = controller,
                                onBack = { navController.popBackStack() },
                                onOpenKeyEditor = { provider -> navController.navigate("key/${provider.name}") },
                                onOpenActionPicker = { navController.navigate("actions") },
                                onOpenRecentTaps = { navController.navigate("taps") },
                            )
                        }
                        composable("key/{provider}") { entry ->
                            val raw = entry.arguments?.getString("provider")
                            val provider = KeyProvider.entries.firstOrNull { it.name == raw } ?: KeyProvider.OPEN_ROUTER
                            KeyEditorScreen(
                                provider = provider,
                                onBack = { navController.popBackStack() },
                            )
                        }
                        composable("actions") {
                            ActionModelPickerScreen(
                                controller = controller,
                                onBack = { navController.popBackStack() },
                                onOpenProviderPicker = { navController.navigate("providers") },
                            )
                        }
                        composable("providers") {
                            ProviderPickerScreen(
                                controller = controller,
                                onBack = { navController.popBackStack() },
                            )
                        }
                        composable("taps") {
                            RecentTapsScreen(
                                controller = controller,
                                onBack = { navController.popBackStack() },
                            )
                        }
                    }
                }
            }
        }
    }
}
