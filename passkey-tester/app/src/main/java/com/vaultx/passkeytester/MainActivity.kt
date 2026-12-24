package com.vaultx.passkeytester

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CreatePublicKeyCredentialRequest
import androidx.credentials.CreatePublicKeyCredentialResponse
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetPublicKeyCredentialOption
import androidx.credentials.PublicKeyCredential
import androidx.credentials.exceptions.CreateCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialCancellationException
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val store = TestKeyStore(this)
        val apkOrigin = computeCurrentApkOrigin()

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFF8B5CF6),
                    onPrimary = Color.White,
                    secondary = Color(0xFF10B981),
                    background = Color(0xFF000000),
                    surface = Color(0xFF12111B),
                    onSurface = Color(0xFFFFFFFF),
                    onBackground = Color(0xFFFFFFFF),
                    surfaceVariant = Color(0xFF1D1B2C),
                    onSurfaceVariant = Color(0xFFB2B0C9),
                    error = Color(0xFFF87171)
                )
            ) {
                PasskeyTesterScreen(
                    activity = this,
                    store = store,
                    apkOrigin = apkOrigin
                )
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun computeCurrentApkOrigin(): String = runCatching {
        val sig = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val info = packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
            if (info?.hasMultipleSigners() == true) info.apkContentsSigners.firstOrNull()
            else info?.signingCertificateHistory?.firstOrNull()
        } else {
            packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNATURES).signatures?.firstOrNull()
        }
        sig?.let { WebAuthnVerifier.computeAndroidOrigin(it.toByteArray()) } ?: "unavailable"
    }.getOrDefault("unavailable")
}

private enum class TesterBadge(val label: String, val color: Color) {
    IDLE("Ready", Color(0xFF94A3B8)),
    VERIFIED("Verified Locally", Color(0xFF10B981)),
    CANCELLED("Cancelled", Color(0xFFFBBF24)),
    ERROR("Failed", Color(0xFFF87171))
}

@Composable
private fun PasskeyTesterScreen(
    activity: ComponentActivity,
    store: TestKeyStore,
    apkOrigin: String
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credManager = remember { CredentialManager.create(context) }

    var rpId by remember { mutableStateOf(WebAuthnVerifier.DEFAULT_TEST_RP_ID) }
    var userName by remember { mutableStateOf("tester@vaultx.local") }
    var displayName by remember { mutableStateOf("Passkey Test User") }
    var useAllowList by remember { mutableStateOf(true) }

    var savedCred by remember { mutableStateOf(store.load()) }
    var busy by remember { mutableStateOf(false) }
    var badge by remember { mutableStateOf(TesterBadge.IDLE) }
    var statusTitle by remember { mutableStateOf("No request sent yet") }
    var statusDetail by remember { mutableStateOf("Tap Create Passkey to open Android's Credential Manager chooser and select VAULTX.") }
    var checks by remember { mutableStateOf<List<VerificationCheck>>(emptyList()) }
    var rawResponse by remember { mutableStateOf("") }
    var showRaw by remember { mutableStateOf(false) }

    val apiSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF000000))
            .safeDrawingPadding(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("VAULTX Passkey Tester", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text("Standalone AndroidX Credential Manager test app · separate from VAULTX", fontSize = 12.5.sp, color = Color(0xFFB2B0C9))
            }
        }

        // Device & Origin Info Card
        item {
            TesterCard(borderColor = if (apiSupported) Color(0xFF8B5CF6) else Color(0xFFFBBF24)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Environment", fontWeight = FontWeight.SemiBold, color = Color.White)
                    PillBadge(
                        text = if (apiSupported) "Android API ${Build.VERSION.SDK_INT} (Supported)" else "API ${Build.VERSION.SDK_INT} (Requires 34+)",
                        color = if (apiSupported) Color(0xFF10B981) else Color(0xFFFBBF24)
                    )
                }
                Text("Package: ${context.packageName}", fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = Color(0xFFB2B0C9))
                Text("Origin: $apkOrigin", fontSize = 11.5.sp, fontFamily = FontFamily.Monospace, color = Color(0xFF94A3B8))
                OutlinedButton(
                    onClick = {
                        val intent = Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE).apply {
                            data = Uri.parse("package:${context.packageName}")
                        }
                        runCatching { context.startActivity(intent) }.onFailure {
                            runCatching { context.startActivity(Intent("android.settings.CREDENTIAL_PROVIDER")) }
                                .onFailure { context.startActivity(Intent(Settings.ACTION_SETTINGS)) }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Open Credential Provider Settings")
                }
            }
        }

        // Honest Test Relying Party Card
        item {
            TesterCard(borderColor = Color(0xFFF59E0B)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = Color(0xFFFBBF24), modifier = Modifier.size(20.dp))
                    Text("LOCAL TEST RP · NO ASSETLINKS SERVER", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFBBF24))
                }
                Text(
                    "This app uses a local test RP domain and performs local ECDSA (ES256) verification. There is NO remote WebAuthn server or /.well-known/assetlinks.json file. If Android/GMS rejects an unverified domain, the exact exception will be shown below.",
                    fontSize = 12.sp,
                    color = Color(0xFFB2B0C9)
                )
                OutlinedTextField(
                    value = rpId,
                    onValueChange = { rpId = it.trim() },
                    label = { Text("Test RP ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = userName,
                    onValueChange = { userName = it },
                    label = { Text("Test Username") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text("Display Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Actions Card
        item {
            TesterCard(borderColor = Color(0xFF3B82F6)) {
                Button(
                    enabled = !busy && rpId.isNotBlank(),
                    onClick = {
                        scope.launch {
                            busy = true
                            checks = emptyList()
                            rawResponse = ""
                            showRaw = false
                            val challenge = WebAuthnVerifier.generateChallengeB64Url()
                            val reqJson = WebAuthnVerifier.buildRegistrationRequestJson(
                                rpId = rpId,
                                rpName = WebAuthnVerifier.DEFAULT_TEST_RP_NAME,
                                userName = userName,
                                displayName = displayName,
                                challengeB64Url = challenge
                            )
                            try {
                                val res = credManager.createCredential(
                                    context = activity,
                                    request = CreatePublicKeyCredentialRequest(
                                        requestJson = reqJson,
                                        preferImmediatelyAvailableCredentials = false
                                    )
                                )
                                when (res) {
                                    is CreatePublicKeyCredentialResponse -> {
                                        val verified = WebAuthnVerifier.verifyRegistrationResponse(
                                            responseJson = res.registrationResponseJson,
                                            expectedRpId = rpId,
                                            expectedChallengeB64Url = challenge,
                                            userName = userName
                                        )
                                        checks = verified.checks
                                        rawResponse = verified.rawJson
                                        if (verified.passed && verified.credential != null) {
                                            store.save(verified.credential)
                                            savedCred = verified.credential
                                            badge = TesterBadge.VERIFIED
                                            statusTitle = "Passkey Created & Verified Locally"
                                            statusDetail = verified.summary
                                        } else {
                                            badge = TesterBadge.ERROR
                                            statusTitle = "Verification Failed"
                                            statusDetail = verified.summary
                                        }
                                    }
                                    else -> {
                                        badge = TesterBadge.ERROR
                                        statusTitle = "Unexpected Credential Type"
                                        statusDetail = "Returned ${res::class.java.simpleName}"
                                    }
                                }
                            } catch (e: CreateCredentialCancellationException) {
                                badge = TesterBadge.CANCELLED
                                statusTitle = "Create Passkey Cancelled"
                                statusDetail = "${e::class.java.simpleName}: ${e.message ?: "User cancelled."}"
                            } catch (e: Exception) {
                                badge = TesterBadge.ERROR
                                statusTitle = "Create Passkey Failed"
                                statusDetail = "${e::class.java.simpleName}: ${e.message ?: "Unknown error."}"
                            } finally {
                                busy = false
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(50.dp)
                ) {
                    Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Create Passkey", fontWeight = FontWeight.SemiBold)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (useAllowList && savedCred != null) "Restrict via allowCredentials" else "Discoverable (empty allowCredentials)",
                        fontSize = 12.5.sp,
                        color = Color(0xFFB2B0C9)
                    )
                    Switch(checked = useAllowList, onCheckedChange = { useAllowList = it })
                }

                Button(
                    enabled = !busy && rpId.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669), contentColor = Color.White),
                    onClick = {
                        scope.launch {
                            busy = true
                            checks = emptyList()
                            rawResponse = ""
                            showRaw = false
                            val challenge = WebAuthnVerifier.generateChallengeB64Url()
                            val allowId = if (useAllowList) savedCred?.credentialIdB64Url else null
                            val reqJson = WebAuthnVerifier.buildAuthenticationRequestJson(
                                rpId = rpId,
                                challengeB64Url = challenge,
                                allowCredentialIdB64Url = allowId
                            )
                            try {
                                val res = credManager.getCredential(
                                    context = activity,
                                    request = GetCredentialRequest.Builder()
                                        .addCredentialOption(GetPublicKeyCredentialOption(requestJson = reqJson))
                                        .build()
                                )
                                when (val cred = res.credential) {
                                    is PublicKeyCredential -> {
                                        val verified = WebAuthnVerifier.verifyAuthenticationResponse(
                                            responseJson = cred.authenticationResponseJson,
                                            expectedRpId = rpId,
                                            expectedChallengeB64Url = challenge,
                                            storedCredential = savedCred
                                        )
                                        checks = verified.checks
                                        rawResponse = verified.rawJson
                                        if (verified.passed) {
                                            verified.updatedSignCount?.let {
                                                store.updateSignCount(it)
                                                savedCred = store.load()
                                            }
                                            badge = TesterBadge.VERIFIED
                                            statusTitle = "Sign-In Assertion Verified!"
                                            statusDetail = verified.summary
                                        } else {
                                            badge = TesterBadge.ERROR
                                            statusTitle = "Assertion Verification Failed"
                                            statusDetail = verified.summary
                                        }
                                    }
                                    else -> {
                                        badge = TesterBadge.ERROR
                                        statusTitle = "Unexpected Credential Type"
                                        statusDetail = "Returned ${cred::class.java.simpleName}"
                                    }
                                }
                            } catch (e: GetCredentialCancellationException) {
                                badge = TesterBadge.CANCELLED
                                statusTitle = "Sign-In Cancelled"
                                statusDetail = "${e::class.java.simpleName}: ${e.message ?: "User cancelled."}"
                            } catch (e: Exception) {
                                badge = TesterBadge.ERROR
                                statusTitle = "Get Passkey Failed"
                                statusDetail = "${e::class.java.simpleName}: ${e.message ?: "Unknown error."}"
                            } finally {
                                busy = false
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(50.dp)
                ) {
                    Icon(Icons.Rounded.Fingerprint, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Get Passkey / Sign In", fontWeight = FontWeight.SemiBold)
                }

                if (busy) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Waiting for Credential Manager...", color = Color(0xFFB2B0C9), fontSize = 13.sp)
                    }
                }
            }
        }

        // Saved Test Public Key Metadata Card
        savedCred?.let { cred ->
            item {
                TesterCard(borderColor = Color(0xFF14B8A6)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Saved Test Public Key", fontWeight = FontWeight.SemiBold, color = Color.White)
                        TextButton(onClick = { store.clear(); savedCred = null }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = Color(0xFFF87171), modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Clear", color = Color(0xFFF87171))
                        }
                    }
                    Text("RP ID: ${cred.rpId} · User: ${cred.userName}", fontSize = 12.5.sp, color = Color(0xFFE2E8F0))
                    Text("Cred ID: ${cred.credentialIdB64Url.take(18)}…", fontSize = 11.5.sp, fontFamily = FontFamily.Monospace, color = Color(0xFF94A3B8))
                    Text("Last verified signCount: ${cred.lastSignCount} (public key only)", fontSize = 12.sp, color = Color(0xFFB2B0C9))
                }
            }
        }

        // Detailed Verification & Error Output Card
        item {
            TesterCard(borderColor = badge.color) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(statusTitle, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.weight(1f))
                    PillBadge(text = badge.label, color = badge.color)
                }
                Text(statusDetail, fontSize = 13.sp, color = Color(0xFFCBD5E1))

                if (checks.isNotEmpty()) {
                    HorizontalDivider(color = Color(0xFF2D2A40))
                    checks.forEach { chk ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (chk.passed) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = if (chk.passed) Color(0xFF10B981) else Color(0xFFF87171),
                                modifier = Modifier.size(16.dp).padding(top = 2.dp)
                            )
                            Column {
                                Text(chk.label, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                                Text(chk.detail, fontSize = 11.5.sp, fontFamily = FontFamily.Monospace, color = Color(0xFF94A3B8))
                            }
                        }
                    }
                }

                if (rawResponse.isNotBlank()) {
                    TextButton(onClick = { showRaw = !showRaw }) {
                        Text(if (showRaw) "Hide Raw JSON" else "Show Raw JSON")
                    }
                    if (showRaw) {
                        Surface(color = Color(0xFF0A0A12), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = rawResponse,
                                fontSize = 10.5.sp,
                                fontFamily = FontFamily.Monospace,
                                color = Color(0xFFA7F3D0),
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TesterCard(borderColor: Color, content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFF12111B),
        border = BorderStroke(1.dp, borderColor.copy(alpha = 0.45f))
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            content()
        }
    }
}

@Composable
private fun PillBadge(text: String, color: Color) {
    Surface(
        shape = CircleShape,
        color = color.copy(alpha = 0.16f),
        border = BorderStroke(0.8.dp, color.copy(alpha = 0.50f))
    ) {
        Box(modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
            Text(text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = color)
        }
    }
}
