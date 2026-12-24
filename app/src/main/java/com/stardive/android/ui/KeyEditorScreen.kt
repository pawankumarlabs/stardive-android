package com.stardive.android.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.stardive.android.data.KeyProvider
import com.stardive.android.data.SecretStore
import com.stardive.android.ui.theme.StardiveBackground
import com.stardive.android.ui.theme.StardiveBlue
import com.stardive.android.ui.theme.StardiveCard
import com.stardive.android.ui.theme.StardiveGreen
import com.stardive.android.ui.theme.StardiveOrange
import com.stardive.android.ui.theme.StardiveRed
import com.stardive.android.ui.theme.StardiveTextSecondary
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KeyEditorScreen(
    provider: KeyProvider,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var saved by remember(provider) { mutableStateOf(SecretStore.get(context, provider.account) != null) }
    var replacing by remember(provider) { mutableStateOf(false) }
    var draft by remember(provider) { mutableStateOf("") }
    var testing by remember(provider) { mutableStateOf(false) }
    var checkResult by remember(provider) { mutableStateOf<KeyProvider.Check?>(null) }
    var confirmRemove by remember { mutableStateOf(false) }

    val editing = !saved || replacing
    val cleanedInput = KeyProvider.cleaned(draft)

    Scaffold(
        containerColor = StardiveBackground,
        topBar = {
            TopAppBar(
                title = { Text(provider.title) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = StardiveBackground,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                ),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Surface(shape = RoundedCornerShape(16.dp), color = StardiveCard) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (editing) {
                        OutlinedTextField(
                            value = draft,
                            onValueChange = {
                                draft = it
                                checkResult = null
                            },
                            label = { Text(if (replacing) "New API key" else "Paste API key") },
                            leadingIcon = { Icon(Icons.Filled.Key, contentDescription = null) },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (draft.isNotEmpty() && cleanedInput == null) {
                            Text(
                                "Enter a single key without spaces.",
                                color = StardiveRed,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Button(
                            onClick = {
                                val key = cleanedInput ?: return@Button
                                if (SecretStore.set(context, provider.account, key)) {
                                    saved = true
                                    replacing = false
                                    draft = ""
                                    checkResult = null
                                }
                            },
                            enabled = cleanedInput != null && checkResult != KeyProvider.Check.REJECTED && !testing,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = StardiveBlue),
                        ) {
                            Text(if (replacing) "Save Replacement" else "Save Key")
                        }
                        if (replacing) {
                            TextButton(
                                onClick = {
                                    replacing = false
                                    draft = ""
                                    checkResult = null
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Cancel Replacement")
                            }
                        }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = StardiveGreen)
                            Spacer(Modifier.width(8.dp))
                            Text("Saved in Android Keystore", color = StardiveGreen, style = MaterialTheme.typography.bodyLarge)
                        }
                        OutlinedButton(
                            onClick = {
                                replacing = true
                                checkResult = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Replace Key")
                        }
                    }
                }
            }

            Text(
                text = when (provider) {
                    KeyProvider.GEMINI -> "Google AI Studio Gemini key (AIza...) runs actions directly on Google's fast free-tier API — no OpenRouter credits needed."
                    KeyProvider.OPEN_ROUTER -> "OpenRouter powers actions and can also transcribe your voice."
                    KeyProvider.SONIOX -> "Soniox transcribes as you speak. Without a key, Automatic uses Android Speech."
                },
                style = MaterialTheme.typography.bodySmall,
                color = StardiveTextSecondary,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            Surface(shape = RoundedCornerShape(16.dp), color = StardiveCard) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            val key = if (editing) cleanedInput else SecretStore.get(context, provider.account)
                            if (key == null) return@OutlinedButton
                            testing = true
                            checkResult = null
                            scope.launch {
                                checkResult = provider.check(key)
                                testing = false
                            }
                        },
                        enabled = !testing && (!editing || cleanedInput != null),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (testing) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("Testing…")
                        } else {
                            Text("Test Connection")
                        }
                    }
                    checkResult?.let { res ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (res == KeyProvider.Check.ACCEPTED) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                                contentDescription = null,
                                tint = if (res == KeyProvider.Check.ACCEPTED) StardiveGreen else StardiveOrange,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = res.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (res == KeyProvider.Check.ACCEPTED) StardiveGreen else StardiveOrange,
                            )
                        }
                    }
                }
            }

            TextButton(
                onClick = {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(provider.dashboardUrl)))
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Get API key from ${provider.title}")
            }

            if (!editing) {
                TextButton(
                    onClick = { confirmRemove = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Remove Key", color = StardiveRed)
                }
            }
        }
    }

    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove ${provider.title} key?") },
            text = { Text("This deletes the key from this phone. It won't revoke it at ${provider.title}.") },
            confirmButton = {
                TextButton(onClick = {
                    SecretStore.remove(context, provider.account)
                    saved = false
                    replacing = false
                    draft = ""
                    checkResult = null
                    confirmRemove = false
                }) {
                    Text("Remove", color = StardiveRed)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemove = false }) { Text("Cancel") }
            },
        )
    }
}
