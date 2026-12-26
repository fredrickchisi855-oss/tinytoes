package zw.co.tinytoes.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Plum = Color(0xFF8F252C)
private val DeepPlum = Color(0xFF641820)
private val Surface = Color(0xFFF4F5F8)
private val Muted = Color(0xFF64748B)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Plum, secondary = Color(0xFFA52B35), background = Surface)) {
                TinyToesNativeRoot()
            }
        }
    }
}

data class SignedInUser(
    val id: String,
    val name: String,
    val username: String,
    val email: String,
    val role: String,
    val branchId: String?
)

@Composable
private fun TinyToesNativeRoot() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var user by remember { mutableStateOf<SignedInUser?>(null) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var restoreError by remember { mutableStateOf("") }

    suspend fun restoreSession() {
        loading = true
        restoreError = ""
        val startedAt = android.os.SystemClock.elapsedRealtime()
        try {
            user = withContext(Dispatchers.IO) { TinyToesApi(context).me() }
            if (user != null) {
                TinyToesSync.schedule(context)
                TinyToesSync.syncNow(context)
                TinyToesPush.activate(context)
            }
        } catch (error: Exception) {
            restoreError = error.message ?: "Unable to connect to Tiny Toes. Check your internet connection."
        }
        val remaining = 4_000L - (android.os.SystemClock.elapsedRealtime() - startedAt)
        if (remaining > 0) kotlinx.coroutines.delay(remaining)
        loading = false
    }

    LaunchedEffect(Unit) { restoreSession() }

    if (loading) {
        Box(Modifier.fillMaxSize().background(Color.White), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Image(painterResource(R.drawable.tinytoes_logo), "Tiny Toes school logo", Modifier.fillMaxWidth(0.58f).heightIn(max = 250.dp))
                Text("Tiny Toes Daycare & Pre-School", color = DeepPlum, fontWeight = FontWeight.Bold)
                CircularProgressIndicator(color = Plum, modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
            }
        }
        return
    }

    if (restoreError.isNotBlank()) {
        Box(Modifier.fillMaxSize().background(Color.White).padding(28.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Image(painterResource(R.drawable.tinytoes_logo), "Tiny Toes school logo", Modifier.fillMaxWidth(0.62f).heightIn(max = 200.dp))
                Text("Connection problem", color = DeepPlum, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(restoreError, color = Muted, style = MaterialTheme.typography.bodyMedium)
                Button(onClick = { scope.launch { restoreSession() } }) { Text("Retry") }
                TextButton(onClick = { restoreError = ""; user = null }) { Text("Continue to sign in") }
            }
        }
        return
    }

    if (user == null) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Surface), contentAlignment = Alignment.Center) {
            val cardWidth = if (maxWidth > 700.dp) 460.dp else maxWidth
            Column(
                Modifier.width(cardWidth).fillMaxHeight().padding(horizontal = 22.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Image(painterResource(R.drawable.tinytoes_logo), "Tiny Toes school logo", Modifier.fillMaxWidth(0.72f).heightIn(max = 220.dp))
                Spacer(Modifier.height(22.dp))
                Text("Welcome Back", style = MaterialTheme.typography.headlineSmall, color = DeepPlum, fontWeight = FontWeight.ExtraBold)
                Text("Sign in to your Tiny Toes account", color = Muted, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(22.dp))
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        OutlinedTextField(
                            value = username, onValueChange = { value: String -> username = value },
                            label = { Text("Username") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = password, onValueChange = { value: String -> password = value },
                            label = { Text("Password") }, singleLine = true,
                            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = { TextButton(onClick = { showPassword = !showPassword }) { Text(if (showPassword) "Hide" else "Show") } },
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (message.isNotBlank()) Text(message, color = Color(0xFFB42318), style = MaterialTheme.typography.bodySmall)
                        Button(
                            onClick = {
                                if (username.isBlank() || password.isBlank()) {
                                    message = "Enter your username and password."
                                } else {
                                    busy = true
                                    message = ""
                                    scope.launch {
                                        val result = withContext(Dispatchers.IO) { TinyToesApi(context).login(username.trim(), password) }
                                        result.onSuccess { signedIn: SignedInUser ->
                                            user = signedIn
                                            password = ""
                                            TinyToesSync.schedule(context)
                                            TinyToesSync.syncNow(context)
                                            TinyToesPush.activate(context)
                                        }
                                            .onFailure { error: Throwable -> message = error.message ?: "Sign-in failed. Please try again." }
                                        busy = false
                                    }
                                }
                            },
                            enabled = !busy && username.isNotBlank() && password.isNotBlank(),
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            if (busy) CircularProgressIndicator(color = Color.White, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            else Text("Sign In", fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text("Secure sign-in • School data stays on the Tiny Toes system", color = Muted, style = MaterialTheme.typography.labelSmall)
            }
        }
    } else {
        NativeWorkspaceShell(user = user!!, onSignOut = {
            scope.launch {
                withContext(Dispatchers.IO) { TinyToesApi(context).logout() }
                user = null
                username = ""
                password = ""
                message = ""
            }
        })
    }
}

data class NativeBranch(val id: String, val name: String, val status: String)

@Composable
private fun NativeWorkspaceShell(user: SignedInUser, onSignOut: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var branches by remember { mutableStateOf<List<NativeBranch>>(emptyList()) }
    var branchesLoading by remember { mutableStateOf(false) }
    var branchError by remember { mutableStateOf("") }

    suspend fun loadBranches() {
        branchesLoading = true
        branchError = ""
        try {
            branches = withContext(Dispatchers.IO) { TinyToesApi(context).branches() }
        } catch (error: Exception) {
            branchError = error.message ?: "Could not load branches."
        }
        branchesLoading = false
    }

    LaunchedEffect(user.id) { loadBranches() }

    Column(Modifier.fillMaxSize().background(Surface)) {
        Column(Modifier.fillMaxWidth().background(Plum).padding(horizontal = 20.dp, vertical = 18.dp)) {
            Text("TINY TOES DAYCARE & PRE-SCHOOL", color = Color.White, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.titleMedium)
            Text("\"Where Little Minds Grow\"", color = Color(0xFFFCE7E7), style = MaterialTheme.typography.bodySmall)
        }
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Welcome, ${user.name}", color = DeepPlum, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(user.role.replaceFirstChar { it.uppercase() } + " workspace", color = Muted)
            if (!user.branchId.isNullOrBlank()) Text("Assigned branch ID: ${user.branchId}", color = Muted)
            if (user.role in setOf("owner", "administrator", "branch_manager")) {
                Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(14.dp)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Branches", color = DeepPlum, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                            TextButton(onClick = { scope.launch { loadBranches() } }, enabled = !branchesLoading) { Text("Refresh") }
                        }
                        if (branchesLoading) CircularProgressIndicator(color = Plum, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                        else if (branchError.isNotBlank()) Text(branchError, color = Color(0xFFB42318), style = MaterialTheme.typography.bodySmall)
                        else if (branches.isEmpty()) Text("No branches were returned for this account.", color = Muted)
                        else branches.forEach { branch ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(branch.name, color = Color(0xFF18181B), fontWeight = FontWeight.SemiBold)
                                    Text("Branch ID: ${branch.id}", color = Muted, style = MaterialTheme.typography.labelSmall)
                                }
                                Text(branch.status.replaceFirstChar { it.uppercase() }, color = if (branch.status == "active") Color(0xFF047857) else Muted, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
            Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(14.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Your account is securely connected", color = DeepPlum, fontWeight = FontWeight.Bold)
                    Text("This is the native Android foundation. Role-specific Tiny Toes modules and offline synchronisation are being added against the existing school API.", color = Muted, style = MaterialTheme.typography.bodyMedium)
                }
            }
            OutlinedButton(onClick = onSignOut, modifier = Modifier.fillMaxWidth()) { Text("Sign Out") }
        }
    }
}
