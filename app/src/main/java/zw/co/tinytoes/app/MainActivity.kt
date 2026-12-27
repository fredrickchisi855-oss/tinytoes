package zw.co.tinytoes.app

import android.os.Bundle
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Plum = Color(0xFF8F252C)
private val DeepPlum = Color(0xFF641820)
private val Surface = Color(0xFFF4F5F8)
private val Muted = Color(0xFF64748B)

class MainActivity : ComponentActivity() {
    private var notificationRoute by mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        notificationRoute = intent.getStringExtra("notification_route").orEmpty()
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Plum, secondary = Color(0xFFA52B35), background = Surface)) {
                TinyToesNativeRoot(
                    notificationRoute = notificationRoute,
                    onNotificationRouteConsumed = { notificationRoute = "" }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        notificationRoute = intent.getStringExtra("notification_route").orEmpty()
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
private fun TinyToesNativeRoot(notificationRoute: String, onNotificationRouteConsumed: () -> Unit) {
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
            user = withContext(Dispatchers.IO) { TinyToesApi(context).meOrCached() }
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
                Text("Where Little Minds Grow", color = Muted, style = MaterialTheme.typography.bodySmall, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
                CircularProgressIndicator(color = Plum, modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
            }
        }
        return
    }

    if (restoreError.isNotBlank()) {
        Box(Modifier.fillMaxSize().background(Color.White).padding(28.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Image(painterResource(R.drawable.tinytoes_logo), "Tiny Toes official school logo", Modifier.size(96.dp).clip(androidx.compose.foundation.shape.CircleShape))
                Text("Tiny Toes Daycare & Pre-School", color = DeepPlum, fontWeight = FontWeight.Bold)
                Text("Where Little Minds Grow", color = Muted, style = MaterialTheme.typography.bodySmall, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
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
                Image(painterResource(R.drawable.tinytoes_logo), "Tiny Toes official school logo", Modifier.size(104.dp).clip(androidx.compose.foundation.shape.CircleShape))
                Text("Tiny Toes Daycare & Pre-School", color = DeepPlum, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Text("Where Little Minds Grow", color = Muted, style = MaterialTheme.typography.bodySmall, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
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
        NativeWorkspaceShell(user = user!!, notificationRoute = notificationRoute, onNotificationRouteConsumed = onNotificationRouteConsumed, onSignOut = {
            scope.launch {
                withContext(Dispatchers.IO) {
                    val api = TinyToesApi(context)
                    runCatching { TinyToesPush.unregisterCurrentToken(context, api) }
                    TinyToesPush.clearLocalAlerts(context)
                    TinyToesSync.cancel(context)
                    api.logout()
                }
                user = null
                username = ""
                password = ""
                message = ""
            }
        })
    }
}

@Composable
private fun NativeWorkspaceShell(user: SignedInUser, notificationRoute: String, onNotificationRouteConsumed: () -> Unit, onSignOut: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val api = remember { TinyToesApi(context) }
    val admin = user.role in setOf("owner", "administrator")
    val canSeeBranches = admin || user.role == "branch_manager"
    val canSeeLearners = user.role in setOf("owner", "administrator", "branch_manager", "accountant", "cashier", "teacher", "receptionist", "parent")
    val canSeeStaff = admin
    val canSeeAttendance = user.role in setOf("owner", "administrator", "branch_manager", "teacher")
    val canSeePerformance = admin

    var branches by remember { mutableStateOf<List<NativeBranch>>(emptyList()) }
    var learners by remember { mutableStateOf<List<NativeLearner>>(emptyList()) }
    var staff by remember { mutableStateOf<List<NativeStaffUser>>(emptyList()) }
    var selectedBranch by remember { mutableStateOf(user.branchId.orEmpty()) }
    var section by remember { mutableStateOf("Home") }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var syncPendingCount by remember { mutableStateOf(0) }
    var syncLastSuccess by remember { mutableStateOf("") }
    var syncMessage by remember { mutableStateOf("") }
    var attendanceDate by remember { mutableStateOf(java.time.LocalDate.now().toString()) }
    var attendanceSummary by remember { mutableStateOf("") }
    var attendanceRows by remember { mutableStateOf<List<NativeAttendanceRecord>>(emptyList()) }
    var learnerNameInput by remember { mutableStateOf("") }
    var learnerClassInput by remember { mutableStateOf("") }
    var guardianNameInput by remember { mutableStateOf("") }
    var guardianPhoneInput by remember { mutableStateOf("") }
    var learnerSaveMessage by remember { mutableStateOf("") }
    var academicLearnerId by remember { mutableStateOf("") }
    var academicYearInput by remember { mutableStateOf(java.time.LocalDate.now().year.toString()) }
    var academicTermInput by remember { mutableStateOf("1") }
    var academicFeeInputs by remember { mutableStateOf(listOf("0", "0", "0", "0", "0")) }
    var academicMessage by remember { mutableStateOf("") }
    var academicRecords by remember { mutableStateOf<Map<String, org.json.JSONObject>>(emptyMap()) }
    var termBalanceRows by remember { mutableStateOf<List<Pair<String, org.json.JSONObject>>>(emptyList()) }
    var balanceYear by remember { mutableStateOf(java.time.LocalDate.now().year.toString()) }
    var balanceTerm by remember { mutableStateOf("1") }
    var performanceBranches by remember { mutableStateOf<List<org.json.JSONObject>>(emptyList()) }
    var performancePeriod by remember { mutableStateOf("") }
    var weeklyReviews by remember { mutableStateOf<List<org.json.JSONObject>>(emptyList()) }
    var receptionRows by remember { mutableStateOf<List<org.json.JSONObject>>(emptyList()) }
    var receptionSummaryDate by remember { mutableStateOf(java.time.LocalDate.now().toString()) }
    var receptionRegisterFilter by remember { mutableStateOf("All") }
    var receptionEntryDate by remember { mutableStateOf(java.time.LocalDate.now().toString()) }
    var receptionEntryKind by remember { mutableStateOf("Visitor") }
    var receptionEntryName by remember { mutableStateOf("") }
    var receptionEntryDetails by remember { mutableStateOf("") }
    var receptionEntryStatus by remember { mutableStateOf("Open") }
    var receptionNeedsAdmin by remember { mutableStateOf(false) }
    var receptionEntryMessage by remember { mutableStateOf("") }
    var receptionActivityRows by remember { mutableStateOf<List<org.json.JSONObject>>(emptyList()) }
    var qrToken by remember { mutableStateOf("") }
    var qrExpiry by remember { mutableStateOf("") }
    var pickupQrValidityHours by remember { mutableStateOf(context.getSharedPreferences("tinytoes_pickup_settings", android.content.Context.MODE_PRIVATE).getString("validity_hours", "24") ?: "24") }
    var qrLearnerName by remember { mutableStateOf("") }
    var pickupTokenInput by remember { mutableStateOf("") }
    var pickupPinInput by remember { mutableStateOf("") }
    var pickupVerifyResult by remember { mutableStateOf("") }
    var pickupVerifiedIdentity by remember { mutableStateOf("") }
    var pickupCanConfirmRelease by remember { mutableStateOf(false) }
    var expenseDate by remember { mutableStateOf(java.time.LocalDate.now().toString()) }
    var expenseFromDate by remember { mutableStateOf(java.time.LocalDate.now().withDayOfMonth(1).toString()) }
    var expenseToDate by remember { mutableStateOf(java.time.LocalDate.now().toString()) }
    var expenseDescription by remember { mutableStateOf("") }
    var expenseCategory by remember { mutableStateOf("") }
    var expenseAmount by remember { mutableStateOf("") }
    var expenseMessage by remember { mutableStateOf("") }
    var expenseRows by remember { mutableStateOf<List<org.json.JSONObject>>(emptyList()) }
    var pendingExpenseDelete by remember { mutableStateOf<org.json.JSONObject?>(null) }
    var transportDate by remember { mutableStateOf(java.time.LocalDate.now().toString()) }
    var transportRouteName by remember { mutableStateOf("") }
    var transportDetails by remember { mutableStateOf("") }
    var transportLearnerId by remember { mutableStateOf("") }
    var transportLearnerPickerExpanded by remember { mutableStateOf(false) }
    var transportVehicle by remember { mutableStateOf("") }
    var transportDriver by remember { mutableStateOf("") }
    var transportPickupTime by remember { mutableStateOf("") }
    var transportDropoffTime by remember { mutableStateOf("") }
    var transportMessage by remember { mutableStateOf("") }
    var transportRows by remember { mutableStateOf<List<org.json.JSONObject>>(emptyList()) }
    var financeLearnerId by remember { mutableStateOf("") }
    var learnerPickerExpanded by remember { mutableStateOf(false) }
    var financeAmount by remember { mutableStateOf("") }
    var financeYear by remember { mutableStateOf(java.time.LocalDate.now().year.toString()) }
    var financeTerm by remember { mutableStateOf("1") }
    var financeDescription by remember { mutableStateOf("") }
    var financeMessage by remember { mutableStateOf("") }
    var selectedFinanceAccountId by remember { mutableStateOf("") }
    var financeAccountPickerExpanded by remember { mutableStateOf(false) }
    var cashierRepaymentAmount by remember { mutableStateOf("") }
    var cashierRepaymentMessage by remember { mutableStateOf("") }
    var cashierLearnerId by remember { mutableStateOf("") }
    var cashierLearnerPickerExpanded by remember { mutableStateOf(false) }
    var cashierReceiptDate by remember { mutableStateOf(java.time.LocalDate.now().toString()) }
    var cashierReceiptAmount by remember { mutableStateOf("") }
    var cashierReceiptPurpose by remember { mutableStateOf("School Fees") }
    var cashierReceiptMethod by remember { mutableStateOf("Cash") }
    var cashierReceiptAssignTerm by remember { mutableStateOf(false) }
    var cashierReceiptAcademicYear by remember { mutableStateOf(java.time.LocalDate.now().year.toString()) }
    var cashierReceiptAcademicTerm by remember { mutableStateOf("1") }
    var cashierReceiptMessage by remember { mutableStateOf("") }
    var cashUpDate by remember { mutableStateOf(java.time.LocalDate.now().toString()) }
    var cashUpCountedCash by remember { mutableStateOf("") }
    var cashierReceiptRows by remember { mutableStateOf<List<org.json.JSONObject>>(emptyList()) }
    var cashierVoidReason by remember { mutableStateOf("") }
    var cashierVoidMessage by remember { mutableStateOf("") }
    var voidRequestRows by remember { mutableStateOf<List<org.json.JSONObject>>(emptyList()) }
    var voidDecisionReason by remember { mutableStateOf("") }
    var voidRequestMessage by remember { mutableStateOf("") }
    var voidSettingsUnlimited by remember { mutableStateOf(false) }
    var unlimitedVoidConfirmed by remember { mutableStateOf(false) }
    var voidSettingsLimitInput by remember { mutableStateOf("0.00") }
    var voidSettingsMessage by remember { mutableStateOf("") }
    var staffFullName by remember { mutableStateOf("") }
    var staffUsername by remember { mutableStateOf("") }
    var staffPassword by remember { mutableStateOf("") }
    var staffEmail by remember { mutableStateOf("") }
    var staffRole by remember { mutableStateOf("teacher") }
    var staffAccountMessage by remember { mutableStateOf("") }
    var parentFullName by remember { mutableStateOf("") }
    var parentUsername by remember { mutableStateOf("") }
    var parentPassword by remember { mutableStateOf("") }
    var parentEmail by remember { mutableStateOf("") }
    var parentLearnerId by remember { mutableStateOf("") }
    var parentLearnerPickerExpanded by remember { mutableStateOf(false) }
    var parentAccountMessage by remember { mutableStateOf("") }
    var financeRows by remember { mutableStateOf<List<Pair<String, org.json.JSONObject>>>(emptyList()) }
    var reportRows by remember { mutableStateOf<List<Pair<String, org.json.JSONObject>>>(emptyList()) }
    var ledgerRows by remember { mutableStateOf<List<Pair<String, org.json.JSONObject>>>(emptyList()) }
    var ledgerFromDate by remember { mutableStateOf(java.time.LocalDate.now().withDayOfMonth(1).toString()) }
    var ledgerToDate by remember { mutableStateOf(java.time.LocalDate.now().toString()) }
    var ledgerMessage by remember { mutableStateOf("") }
    var pendingCsvContent by remember { mutableStateOf("") }
    var paymentBalanceRows by remember { mutableStateOf<List<Pair<String, org.json.JSONObject>>>(emptyList()) }
    var managementRows by remember { mutableStateOf<List<Pair<String, org.json.JSONObject>>>(emptyList()) }
    var lessonRows by remember { mutableStateOf<List<org.json.JSONObject>>(emptyList()) }
    var lessonDateInput by remember { mutableStateOf(java.time.LocalDate.now().toString()) }
    var lessonClassInput by remember { mutableStateOf("") }
    var lessonTitleInput by remember { mutableStateOf("") }
    var lessonObjectivesInput by remember { mutableStateOf("") }
    var lessonMaterialsInput by remember { mutableStateOf("") }
    var lessonMessage by remember { mutableStateOf("") }
    var noticeRows by remember { mutableStateOf<List<org.json.JSONObject>>(emptyList()) }
    var noticeDateInput by remember { mutableStateOf(java.time.LocalDate.now().toString()) }
    var noticeGroupInput by remember { mutableStateOf("All Classes") }
    var noticeTitleInput by remember { mutableStateOf("") }
    var noticeBodyInput by remember { mutableStateOf("") }
    var noticeStatus by remember { mutableStateOf("") }
    var careLogRows by remember { mutableStateOf<List<org.json.JSONObject>>(emptyList()) }
    var careDateInput by remember { mutableStateOf(java.time.LocalDate.now().toString()) }
    var careLearnerId by remember { mutableStateOf("") }
    var careMealInput by remember { mutableStateOf("") }
    var careNapInput by remember { mutableStateOf("") }
    var careNoteInput by remember { mutableStateOf("") }
    var careLogStatus by remember { mutableStateOf("") }
    var parentMessageRows by remember { mutableStateOf<List<org.json.JSONObject>>(emptyList()) }
    var activityAlertRows by remember { mutableStateOf<List<org.json.JSONObject>>(emptyList()) }
    var messageLearnerId by remember { mutableStateOf("") }
    var messageBodyInput by remember { mutableStateOf("") }
    var parentMessageStatus by remember { mutableStateOf("") }
    var pdfExportMessage by remember { mutableStateOf("") }
    var pendingPdfRange by remember { mutableStateOf<Pair<String, String>?>(null) }
    var pendingReceiptPdf by remember { mutableStateOf<org.json.JSONObject?>(null) }
    var receiptPdfMessage by remember { mutableStateOf("") }
    val pickupScanLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            val scanned = result.data?.getStringExtra("SCAN_RESULT").orEmpty()
            if (scanned.isNotBlank()) {
                pickupTokenInput = scanned.trim()
                pickupVerifyResult = "QR scanned. Enter the collector's six-digit PIN to continue."
                pickupVerifiedIdentity = ""
            } else {
                pickupVerifyResult = "No QR token was returned. Please scan again."
            }
        } else {
            pickupVerifyResult = "QR scanning cancelled."
        }
    }
    val pdfLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri: Uri? ->
        val range = pendingPdfRange
        if (uri != null && range != null) {
            runCatching { writeExpenseReportPdf(context, uri, range.first, range.second, expenseRows) }
                .onSuccess { pdfExportMessage = "PDF report saved successfully." }
                .onFailure { pdfExportMessage = "Could not save PDF: ${it.message ?: "unknown error"}" }
        } else if (uri == null) pdfExportMessage = "PDF export cancelled."
    }

    val receiptPdfLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri: Uri? ->
        val receipt = pendingReceiptPdf
        if (uri != null && receipt != null) {
            val learnerName = learners.firstOrNull { it.id == receipt.optString("learnerId") }?.fullName.orEmpty()
            val branchName = branches.firstOrNull { it.id == receipt.optString("_branch_id") }?.name.orEmpty()
            runCatching { writeReceiptPdf(context, uri, receipt, learnerName, branchName) }
                .onSuccess { receiptPdfMessage = "Receipt PDF saved successfully." }
                .onFailure { receiptPdfMessage = "Could not save receipt PDF: " + (it.message ?: "unknown error") }
        } else if (uri == null) {
            receiptPdfMessage = "Receipt PDF export cancelled."
        }
    }
    
    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                val output = context.contentResolver.openOutputStream(uri) ?: error("Could not open the selected file.")
                output.bufferedWriter().use { it.write(pendingCsvContent) }
            }.onSuccess { ledgerMessage = "Financial CSV saved successfully." }
                .onFailure { ledgerMessage = "Could not save financial CSV: " + (it.message ?: "unknown error") }
        } else {
            ledgerMessage = "CSV export cancelled."
        }
    }

    suspend fun loadLearnersWithCache(): List<NativeLearner> {
        return try {
            withContext(Dispatchers.IO) { api.learners() }
        } catch (error: java.io.IOException) {
            if (error is ApiException && error.statusCode !in 500..599) throw error
            withContext(Dispatchers.IO) {
                val cacheBranch = if (admin) selectedBranch.takeIf { it.isNotBlank() && it != "all" } else user.branchId
                val repository = TinyToesOfflineRepository(context)
                val learnerData = linkedMapOf<String, Pair<String?, org.json.JSONObject>>()
                repository.cachedRecords("learner", cacheBranch).forEach { record ->
                    val data = runCatching { org.json.JSONObject(record.dataJson) }.getOrNull() ?: return@forEach
                    learnerData[record.recordId] = record.branchId to data
                }
                repository.pendingOperations().filter { it.entityType == "learner" }.forEach { operation ->
                    if (!cacheBranch.isNullOrBlank() && operation.branchId != cacheBranch) return@forEach
                    if (operation.action == "delete") learnerData.remove(operation.recordId)
                    else learnerData[operation.recordId] = operation.branchId to org.json.JSONObject(operation.dataJson)
                }
                learnerData.mapNotNull { (recordId, cachedItem) ->
                    val (cachedBranchId, data) = cachedItem
                    NativeLearner(
                        id = data.optString("id").ifBlank { recordId },
                        branchId = data.optString("branchId").ifBlank { data.optString("branch_id").ifBlank { cachedBranchId.orEmpty() } },
                        fullName = data.optString("fullName").ifBlank { data.optString("full_name").ifBlank { data.optString("name") } },
                        dateOfBirth = data.optString("dateOfBirth").ifBlank { data.optString("date_of_birth") }.takeIf { it.isNotBlank() && it != "null" },
                        guardianName = data.optString("guardianName").ifBlank { data.optString("guardian_name") }.takeIf { it.isNotBlank() && it != "null" },
                        guardianPhone = data.optString("guardianPhone").ifBlank { data.optString("guardian_phone") }.takeIf { it.isNotBlank() && it != "null" },
                        className = data.optString("className").ifBlank { data.optString("class_name").ifBlank { data.optString("group") } }.takeIf { it.isNotBlank() && it != "null" },
                        enrollmentDate = data.optString("enrollmentDate").ifBlank { data.optString("enrollment_date") }.takeIf { it.isNotBlank() && it != "null" },
                        status = data.optString("status").ifBlank { "active" }
                    )
                }
            }
        }
    }

    suspend fun pullRecordsWithCache(branchId: String?): org.json.JSONObject {
        return try {
            withContext(Dispatchers.IO) { api.pullRecords(branchId) }
        } catch (error: java.io.IOException) {
            if (error is ApiException && error.statusCode !in 500..599) throw error
            withContext(Dispatchers.IO) {
                val cacheBranch = branchId?.takeIf { it.isNotBlank() && it != "all" }
                val repository = TinyToesOfflineRepository(context)
                val cached = repository.cachedRecords(branchId = cacheBranch)
                val byKey = linkedMapOf<String, org.json.JSONObject>()
                cached.forEach { record ->
                    val key = record.entityType + "|" + record.recordId
                    byKey[key] = org.json.JSONObject()
                        .put("entity_type", record.entityType)
                        .put("record_id", record.recordId)
                        .put("branch_id", record.branchId)
                        .put("revision", record.revision)
                        .put("updated_at", record.updatedAt)
                        .put("deleted_at", record.deletedAt)
                        .put("data", org.json.JSONObject(record.dataJson))
                }
                repository.pendingOperations().forEach { operation ->
                    if (!cacheBranch.isNullOrBlank() && operation.branchId != cacheBranch) return@forEach
                    val key = operation.entityType + "|" + operation.recordId
                    if (operation.action == "delete") {
                        byKey.remove(key)
                    } else {
                        byKey[key] = org.json.JSONObject()
                            .put("entity_type", operation.entityType)
                            .put("record_id", operation.recordId)
                            .put("branch_id", operation.branchId)
                            .put("revision", 0)
                            .put("updated_at", operation.createdAt)
                            .put("deleted_at", "")
                            .put("data", org.json.JSONObject(operation.dataJson))
                            .put("pending_offline", true)
                    }
                }
                val rows = org.json.JSONArray()
                byKey.values.forEach { rows.put(it) }
                org.json.JSONObject().put("records", rows).put("offline_cache", true)
            }
        }
    }

    suspend fun loadSection(target: String) {
        section = target
        loading = true
        error = ""
        try {
            when (target) {
                "Sync" -> {
                    val repository = TinyToesOfflineRepository(context)
                    syncPendingCount = withContext(Dispatchers.IO) { repository.pendingCount() }
                    syncLastSuccess = context.getSharedPreferences("tinytoes_sync_state", android.content.Context.MODE_PRIVATE)
                        .getString("last_server_time", "").orEmpty()
                    syncMessage = ""
                }
                "Financial CSV" -> {
                    val branch = if (admin) selectedBranch.takeIf { it.isNotBlank() && it != "all" } else user.branchId
                    val pulled = withContext(Dispatchers.IO) { pullRecordsWithCache(branch) }
                    val records = pulled.optJSONArray("records")
                    ledgerRows = (0 until (records?.length() ?: 0)).mapNotNull { index ->
                        val row = records?.optJSONObject(index) ?: return@mapNotNull null
                        val type = row.optString("entity_type")
                        if (type !in setOf("receipt", "expense", "expense_recovery", "fee_credit", "credit_account", "transport") || row.optString("deleted_at").isNotBlank()) return@mapNotNull null
                        val data = row.optJSONObject("data") ?: return@mapNotNull null
                        type to org.json.JSONObject(data.toString()).put("_record_id", row.optString("record_id")).put("_branch_id", row.optString("branch_id"))
                    }.sortedByDescending { it.second.optString("date").ifBlank { it.second.optString("createdAt") } }
                    ledgerMessage = ""
                }
                "Void Rules" -> {
                    val result = withContext(Dispatchers.IO) { api.voidSettings() }
                    voidSettingsUnlimited = result.optBoolean("unlimited", result.isNull("auto_limit_minor"))
                    voidSettingsLimitInput = if (result.isNull("auto_limit_minor")) "" else
                        "%.2f".format(result.optLong("auto_limit_minor") / 100.0)
                    voidSettingsMessage = ""
                }
                "Receipt Void Requests" -> {
                    val result = withContext(Dispatchers.IO) { api.voidRequests() }
                    val requests = result.optJSONArray("requests")
                    voidRequestRows = (0 until (requests?.length() ?: 0)).mapNotNull { index -> requests?.optJSONObject(index) }
                }
                "Activity Alerts" -> {
                    val prefs = context.getSharedPreferences("tinytoes_activity_alerts", android.content.Context.MODE_PRIVATE)
                    val saved = runCatching { org.json.JSONArray(prefs.getString("items", "[]")) }.getOrDefault(org.json.JSONArray())
                    activityAlertRows = (0 until saved.length()).mapNotNull { index -> saved.optJSONObject(index) }
                        .sortedByDescending { it.optString("receivedAt") }
                }
                "Branches" -> branches = withContext(Dispatchers.IO) { api.branches() }
                "Expense Management" -> {
                    val branch = if (admin) selectedBranch else user.branchId
                    val pulled = withContext(Dispatchers.IO) { pullRecordsWithCache(branch) }
                    val records = pulled.optJSONArray("records")
                    expenseRows = (0 until (records?.length() ?: 0)).mapNotNull { i ->
                        val row = records?.optJSONObject(i) ?: return@mapNotNull null
                        if (row.optString("entity_type") != "expense" || row.optString("deleted_at").isNotBlank()) return@mapNotNull null
                        val data = row.optJSONObject("data") ?: return@mapNotNull null
                        org.json.JSONObject(data.toString()).put("_record_id", row.optString("record_id")).put("_branch_id", row.optString("branch_id"))
                    }
                }
                "Transport Management" -> {
                    learners = withContext(Dispatchers.IO) { loadLearnersWithCache() }
                    val branch = if (admin) selectedBranch.takeIf { it.isNotBlank() && it != "all" } else user.branchId
                    val pulled = withContext(Dispatchers.IO) { pullRecordsWithCache(branch) }
                    val records = pulled.optJSONArray("records")
                    transportRows = (0 until (records?.length() ?: 0)).mapNotNull { i ->
                        val row = records?.optJSONObject(i) ?: return@mapNotNull null
                        if (row.optString("entity_type") != "transport" || row.optString("deleted_at").isNotBlank()) return@mapNotNull null
                        row.optJSONObject("data")
                    }
                }
                "Home" -> {
                    if (admin) {
                        val branch = selectedBranch.takeIf { it.isNotBlank() && it != "all" }
                        learners = withContext(Dispatchers.IO) { loadLearnersWithCache() }
                        staff = withContext(Dispatchers.IO) { api.staffUsers() }
                        val pulled = withContext(Dispatchers.IO) { pullRecordsWithCache(branch) }
                        val records = pulled.optJSONArray("records")
                        managementRows = (0 until (records?.length() ?: 0)).mapNotNull { i ->
                            val row = records?.optJSONObject(i) ?: return@mapNotNull null
                            val type = row.optString("entity_type")
                            if (type !in setOf("receipt", "expense", "attendance", "reception_record", "fee_credit", "credit_account") || row.optString("deleted_at").isNotBlank()) return@mapNotNull null
                            val data = row.optJSONObject("data") ?: return@mapNotNull null
                            type to org.json.JSONObject(data.toString()).put("_branch_id", row.optString("branch_id"))
                        }
                    }
                }
                "Payment Balances" -> {
                    branches = withContext(Dispatchers.IO) { api.branches() }
                    val branch = if (admin) selectedBranch else user.branchId
                    val pulled = withContext(Dispatchers.IO) { pullRecordsWithCache(branch) }
                    val records = pulled.optJSONArray("records")
                    paymentBalanceRows = (0 until (records?.length() ?: 0)).mapNotNull { i ->
                        val row = records?.optJSONObject(i) ?: return@mapNotNull null
                        if (row.optString("entity_type") != "receipt" || row.optString("deleted_at").isNotBlank()) return@mapNotNull null
                        val data = row.optJSONObject("data") ?: return@mapNotNull null
                        if (data.optString("status") == "Voided") return@mapNotNull null
                        "receipt" to org.json.JSONObject(data.toString())
                            .put("_record_id", row.optString("record_id"))
                            .put("_branch_id", row.optString("branch_id"))
                    }
                }
                "Reports & Balances" -> {
                    val branch = if (admin) selectedBranch else user.branchId
                    val pulled = withContext(Dispatchers.IO) { pullRecordsWithCache(branch) }
                    val records = pulled.optJSONArray("records")
                    reportRows = (0 until (records?.length() ?: 0)).mapNotNull { i ->
                        val row = records?.optJSONObject(i) ?: return@mapNotNull null
                        val type = row.optString("entity_type")
                        if (type !in setOf("expense", "receipt", "fee_credit", "credit_account") || row.optString("deleted_at").isNotBlank()) return@mapNotNull null
                        val data = row.optJSONObject("data") ?: return@mapNotNull null
                        type to org.json.JSONObject(data.toString()).put("_record_id", row.optString("record_id"))
                    }
                }
                "Term Balances" -> {
                    val branch = if (admin) selectedBranch else user.branchId
                    val pulled = withContext(Dispatchers.IO) { pullRecordsWithCache(branch) }
                    val records = pulled.optJSONArray("records")
                    termBalanceRows = (0 until (records?.length() ?: 0)).mapNotNull { i ->
                        val row = records?.optJSONObject(i) ?: return@mapNotNull null
                        val type = row.optString("entity_type")
                        if (type !in setOf("learner", "receipt", "fee_credit") || row.optString("deleted_at").isNotBlank()) return@mapNotNull null
                        val data = row.optJSONObject("data") ?: return@mapNotNull null
                        type to org.json.JSONObject(data.toString()).put("_record_id", row.optString("record_id"))
                    }
                }
                "Academic Terms" -> {
                    val branch = if (admin) selectedBranch else user.branchId
                    learners = withContext(Dispatchers.IO) { loadLearnersWithCache() }
                    val pulled = withContext(Dispatchers.IO) { pullRecordsWithCache(branch) }
                    val records = pulled.optJSONArray("records")
                    academicRecords = (0 until (records?.length() ?: 0)).mapNotNull { i ->
                        val row = records?.optJSONObject(i) ?: return@mapNotNull null
                        if (row.optString("entity_type") != "learner" || row.optString("deleted_at").isNotBlank()) return@mapNotNull null
                        val data = row.optJSONObject("data") ?: return@mapNotNull null
                        row.optString("record_id") to org.json.JSONObject(data.toString())
                    }.toMap()
                    if (academicLearnerId.isBlank()) academicLearnerId = learners.firstOrNull { it.status.equals("active", true) && (admin.not() || it.branchId == branch) }?.id.orEmpty()
                }
                "Cash-Up" -> {
                    val branch = user.branchId
                    val pulled = withContext(Dispatchers.IO) { pullRecordsWithCache(branch) }
                    val records = pulled.optJSONArray("records")
                    cashierReceiptRows = (0 until (records?.length() ?: 0)).mapNotNull { i ->
                        val row = records?.optJSONObject(i) ?: return@mapNotNull null
                        if (row.optString("entity_type") != "receipt" || row.optString("deleted_at").isNotBlank()) return@mapNotNull null
                        val data = row.optJSONObject("data") ?: return@mapNotNull null
                        org.json.JSONObject(data.toString()).put("_record_id", row.optString("record_id"))
                    }.sortedByDescending { it.optString("date") }
                }
                "Cashier POS" -> {
                    learners = withContext(Dispatchers.IO) { loadLearnersWithCache() }
                    val branch = user.branchId
                    val pulled = withContext(Dispatchers.IO) { pullRecordsWithCache(branch) }
                    val records = pulled.optJSONArray("records")
                    cashierReceiptRows = (0 until (records?.length() ?: 0)).mapNotNull { i ->
                        val row = records?.optJSONObject(i) ?: return@mapNotNull null
                        if (row.optString("entity_type") != "receipt" || row.optString("deleted_at").isNotBlank()) return@mapNotNull null
                        val data = row.optJSONObject("data") ?: return@mapNotNull null
                        org.json.JSONObject(data.toString())
                            .put("_record_id", row.optString("record_id"))
                            .put("_branch_id", row.optString("branch_id"))
                    }.sortedByDescending { it.optString("date") }
                    if (cashierLearnerId.isBlank()) {
                        cashierLearnerId = learners.firstOrNull { it.status.equals("active", true) && it.branchId == branch }?.id.orEmpty()
                    }
                }
                "Fee Credits & Pay Later" -> {
                    val branch = if (admin) selectedBranch else user.branchId
                    learners = withContext(Dispatchers.IO) { loadLearnersWithCache() }
                    val pulled = withContext(Dispatchers.IO) { pullRecordsWithCache(branch) }
                    val records = pulled.optJSONArray("records")
                    financeRows = (0 until (records?.length() ?: 0)).mapNotNull { i ->
                        val row = records?.optJSONObject(i) ?: return@mapNotNull null
                        val type = row.optString("entity_type")
                        if (type !in setOf("fee_credit", "credit_account") || row.optString("deleted_at").isNotBlank()) return@mapNotNull null
                        val data = row.optJSONObject("data") ?: return@mapNotNull null
                        data.put("_record_id", row.optString("record_id")).put("_branch_id", row.optString("branch_id"))
                        type to data
                    }
                }
                "School Notices" -> {
                    learners = withContext(Dispatchers.IO) { loadLearnersWithCache() }
                    val branch = if (admin) selectedBranch else user.branchId ?: learners.firstOrNull()?.branchId
                    val pulled = withContext(Dispatchers.IO) { pullRecordsWithCache(branch) }
                    val records = pulled.optJSONArray("records")
                    val myLearner = learners.firstOrNull()
                    noticeRows = (0 until (records?.length() ?: 0)).mapNotNull { i ->
                        val row = records?.optJSONObject(i) ?: return@mapNotNull null
                        if (row.optString("entity_type") != "notice" || row.optString("deleted_at").isNotBlank()) return@mapNotNull null
                        val data = row.optJSONObject("data") ?: return@mapNotNull null
                        val target = data.optString("targetGroup", "All Classes")
                        if (user.role == "parent" && myLearner != null &&
                            target !in setOf("All Classes", "All") && target != myLearner.className) return@mapNotNull null
                        org.json.JSONObject(data.toString()).put("_record_id", row.optString("record_id"))
                    }.sortedByDescending { it.optString("date") }
                }
                "Care & Meals" -> {
                    val branch = if (admin) selectedBranch else user.branchId
                    learners = withContext(Dispatchers.IO) { loadLearnersWithCache() }
                    val allowedIds = learners.filter { it.branchId == branch || (admin && branch.isBlank()) }.map { it.id }.toSet()
                    if (careLearnerId !in allowedIds) careLearnerId = allowedIds.firstOrNull().orEmpty()
                    val pulled = withContext(Dispatchers.IO) { pullRecordsWithCache(branch) }
                    val records = pulled.optJSONArray("records")
                    careLogRows = (0 until (records?.length() ?: 0)).mapNotNull { i ->
                        val row = records?.optJSONObject(i) ?: return@mapNotNull null
                        if (row.optString("entity_type") != "care_log" || row.optString("deleted_at").isNotBlank()) return@mapNotNull null
                        val data = row.optJSONObject("data") ?: return@mapNotNull null
                        if (data.optString("learnerId") !in allowedIds) return@mapNotNull null
                        org.json.JSONObject(data.toString()).put("_record_id", row.optString("record_id"))
                    }.sortedByDescending { it.optString("date") }
                }
                "Parent Messages" -> {
                    learners = withContext(Dispatchers.IO) { loadLearnersWithCache() }
                    val branch = if (admin) selectedBranch else user.branchId
                    val allowedIds = learners.map { it.id }.toSet()
                    if (user.role == "parent") messageLearnerId = learners.firstOrNull()?.id.orEmpty()
                    else if (messageLearnerId !in allowedIds) messageLearnerId = learners.firstOrNull()?.id.orEmpty()
                    val pulled = withContext(Dispatchers.IO) { pullRecordsWithCache(branch) }
                    val records = pulled.optJSONArray("records")
                    parentMessageRows = (0 until (records?.length() ?: 0)).mapNotNull { i ->
                        val row = records?.optJSONObject(i) ?: return@mapNotNull null
                        if (row.optString("entity_type") != "parent_message" || row.optString("deleted_at").isNotBlank()) return@mapNotNull null
                        val data = row.optJSONObject("data") ?: return@mapNotNull null
                        if (data.optString("learnerId") !in allowedIds) return@mapNotNull null
                        org.json.JSONObject(data.toString()).put("_record_id", row.optString("record_id"))
                    }.sortedBy { it.optString("sentAt") }
                }
                "Lesson Planner" -> {
                    val branch = if (admin) selectedBranch else user.branchId
                    learners = withContext(Dispatchers.IO) { loadLearnersWithCache() }
                    val pulled = withContext(Dispatchers.IO) { pullRecordsWithCache(branch) }
                    val records = pulled.optJSONArray("records")
                    lessonRows = (0 until (records?.length() ?: 0)).mapNotNull { i ->
                        val row = records?.optJSONObject(i) ?: return@mapNotNull null
                        if (row.optString("entity_type") != "lesson_plan" || row.optString("deleted_at").isNotBlank()) return@mapNotNull null
                        val data = row.optJSONObject("data") ?: return@mapNotNull null
                        org.json.JSONObject(data.toString()).put("_record_id", row.optString("record_id"))
                    }.sortedByDescending { it.optString("date") }
                }
                "Lesson Schedule" -> {
                    val branch = if (admin) selectedBranch else user.branchId
                    val pulled = withContext(Dispatchers.IO) { pullRecordsWithCache(branch) }
                    val records = pulled.optJSONArray("records")
                    lessonRows = (0 until (records?.length() ?: 0)).mapNotNull { i ->
                        val row = records?.optJSONObject(i) ?: return@mapNotNull null
                        if (row.optString("entity_type") != "lesson_plan" || row.optString("deleted_at").isNotBlank()) return@mapNotNull null
                        val data = row.optJSONObject("data") ?: return@mapNotNull null
                        org.json.JSONObject(data.toString()).put("_record_id", row.optString("record_id"))
                    }.sortedBy { it.optString("date") }
                }
                "My Fees & Slips", "My Credits & Pay Later" -> {
                    learners = withContext(Dispatchers.IO) { loadLearnersWithCache() }
                    val childId = learners.firstOrNull()?.id.orEmpty()
                    val branch = user.branchId
                    if (childId.isBlank() || branch.isNullOrBlank()) financeRows = emptyList()
                    else {
                        val pulled = withContext(Dispatchers.IO) { pullRecordsWithCache(branch) }
                        val records = pulled.optJSONArray("records")
                        financeRows = (0 until (records?.length() ?: 0)).mapNotNull { i ->
                            val row = records?.optJSONObject(i) ?: return@mapNotNull null
                            val type = row.optString("entity_type")
                            if (type !in setOf("receipt", "fee_credit", "credit_account") || row.optString("deleted_at").isNotBlank()) return@mapNotNull null
                            val data = row.optJSONObject("data") ?: return@mapNotNull null
                            if (data.optString("learnerId") != childId) return@mapNotNull null
                            type to org.json.JSONObject(data.toString()).put("_record_id", row.optString("record_id")).put("_branch_id", row.optString("branch_id"))
                        }.sortedByDescending { it.second.optString("date").ifBlank { it.second.optString("createdAt") } }
                    }
                }
                "My Attendance" -> {
                    learners = withContext(Dispatchers.IO) { loadLearnersWithCache() }
                    val childId = learners.firstOrNull()?.id.orEmpty()
                    val branch = user.branchId
                    if (childId.isBlank() || branch.isNullOrBlank()) attendanceRows = emptyList()
                    else {
                        val pulled = withContext(Dispatchers.IO) { pullRecordsWithCache(branch) }
                        val records = pulled.optJSONArray("records")
                        attendanceRows = (0 until (records?.length() ?: 0)).mapNotNull { i ->
                            val row = records?.optJSONObject(i) ?: return@mapNotNull null
                            if (row.optString("entity_type") != "attendance" || row.optString("deleted_at").isNotBlank()) return@mapNotNull null
                            val data = row.optJSONObject("data") ?: return@mapNotNull null
                            if (data.optString("learnerId") != childId) return@mapNotNull null
                            NativeAttendanceRecord(
                                learnerId = childId,
                                fullName = learners.firstOrNull()?.fullName.orEmpty(),
                                className = learners.firstOrNull()?.className.orEmpty(),
                                date = data.optString("date"),
                                status = data.optString("status"),
                                notes = data.optString("notes")
                            )
                        }.sortedByDescending { it.date }
                    }
                }
                "My Transport" -> {
                    learners = withContext(Dispatchers.IO) { loadLearnersWithCache() }
                    val childId = learners.firstOrNull()?.id.orEmpty()
                    val branch = user.branchId
                    if (childId.isBlank() || branch.isNullOrBlank()) transportRows = emptyList()
                    else {
                        val pulled = withContext(Dispatchers.IO) { pullRecordsWithCache(branch) }
                        val records = pulled.optJSONArray("records")
                        transportRows = (0 until (records?.length() ?: 0)).mapNotNull { i ->
                            val row = records?.optJSONObject(i) ?: return@mapNotNull null
                            if (row.optString("entity_type") != "transport" || row.optString("deleted_at").isNotBlank()) return@mapNotNull null
                            val data = row.optJSONObject("data") ?: return@mapNotNull null
                            if (data.optString("learnerId") != childId) return@mapNotNull null
                            org.json.JSONObject(data.toString())
                        }.sortedByDescending { it.optString("date") }
                    }
                }
                "School Info" -> {
                    learners = withContext(Dispatchers.IO) { loadLearnersWithCache() }
                    branches = withContext(Dispatchers.IO) { api.branches() }
                }
                "My Child" -> {
                    learners = withContext(Dispatchers.IO) { loadLearnersWithCache() }
                }
                "My Class" -> {
                    learners = withContext(Dispatchers.IO) { loadLearnersWithCache() }
                }
                "Learners" -> learners = withContext(Dispatchers.IO) { loadLearnersWithCache() }
                "Staff Accounts", "Parent Portal Accounts" -> {
                    staff = withContext(Dispatchers.IO) { api.staffUsers() }
                    if (target == "Parent Portal Accounts") learners = withContext(Dispatchers.IO) { loadLearnersWithCache() }
                }
                "Attendance" -> {
                    val branch = selectedBranch.ifBlank { branches.firstOrNull()?.id.orEmpty() }
                    if (branch.isBlank()) error = "Choose a branch before viewing attendance."
                    else {
                        selectedBranch = branch
                        val resultRows = try {
                            val result = withContext(Dispatchers.IO) { api.attendance(attendanceDate, branch) }
                            val rows = result.optJSONArray("records")
                            (0 until (rows?.length() ?: 0)).mapNotNull { index ->
                                val row = rows?.optJSONObject(index) ?: return@mapNotNull null
                                NativeAttendanceRecord(
                                    learnerId = row.optString("learner_id"),
                                    fullName = row.optString("full_name"),
                                    className = row.optString("class_name"),
                                    status = row.optString("attendance_status").ifBlank { "Not marked" },
                                    notes = row.optString("attendance_notes")
                                )
                            }
                        } catch (networkError: java.io.IOException) {
                            if (networkError is ApiException && networkError.statusCode !in 500..599) throw networkError
                            val cachedLearners = loadLearnersWithCache().filter { it.branchId == branch && it.status.equals("active", true) }
                            val cachedRows = pullRecordsWithCache(branch).optJSONArray("records")
                            val byLearner = (0 until (cachedRows?.length() ?: 0)).mapNotNull { index ->
                                val row = cachedRows?.optJSONObject(index) ?: return@mapNotNull null
                                if (row.optString("entity_type") != "attendance" || row.optString("deleted_at").isNotBlank()) return@mapNotNull null
                                val data = row.optJSONObject("data") ?: return@mapNotNull null
                                if (data.optString("date") != attendanceDate) return@mapNotNull null
                                data.optString("learnerId") to data
                            }.toMap()
                            cachedLearners.map { learner ->
                                val record = byLearner[learner.id]
                                NativeAttendanceRecord(
                                    learnerId = learner.id,
                                    fullName = learner.fullName,
                                    className = learner.className.orEmpty(),
                                    status = record?.optString("status")?.ifBlank { "Not marked" } ?: "Not marked",
                                    notes = record?.optString("notes").orEmpty()
                                )
                            }
                        }
                        attendanceRows = resultRows
                        attendanceSummary = "${attendanceRows.size} learner records for $attendanceDate"
                    }
                }
                "Reception & Pickup" -> {
                    val branch = if (admin) selectedBranch.ifBlank { null } else user.branchId
                    val pulled = withContext(Dispatchers.IO) { pullRecordsWithCache(branch) }
                    val records = pulled.optJSONArray("records")
                    receptionActivityRows = (0 until (records?.length() ?: 0)).mapNotNull { index ->
                        val row = records?.optJSONObject(index) ?: return@mapNotNull null
                        if (row.optString("entity_type") != "reception_record" || row.optString("deleted_at").isNotBlank()) return@mapNotNull null
                        val data = row.optJSONObject("data") ?: return@mapNotNull null
                        org.json.JSONObject(data.toString()).put("_record_id", row.optString("record_id")).put("_branch_id", row.optString("branch_id"))
                    }
                    receptionRows = receptionActivityRows.filter { it.optString("kind") == "authorized_pickup" && it.optString("status") == "Approved" }
                }
                "Branch Performance" -> {
                    val result = withContext(Dispatchers.IO) { api.branchPerformance() }
                    val branchItems = result.optJSONArray("branches")
                    performanceBranches = (0 until (branchItems?.length() ?: 0)).mapNotNull { index -> branchItems?.optJSONObject(index) }
                    val period = result.optJSONObject("period")
                    performancePeriod = if (period != null) period.optString("label").ifBlank { period.optString("from") + " to " + period.optString("to") } else ""
                    val reviewsResult = withContext(Dispatchers.IO) { api.weeklyBranchReviews() }
                    val items = reviewsResult.optJSONArray("reviews")
                    weeklyReviews = (0 until (items?.length() ?: 0)).mapNotNull { index -> items?.optJSONObject(index) }
                }
            }
        } catch (e: Exception) {
            error = e.message ?: "Could not load $target."
        } finally {
            loading = false
        }
    }

    LaunchedEffect(notificationRoute) {
        if (notificationRoute.isNotBlank()) {
            if (canSeeBranches && branches.isEmpty()) {
                runCatching { withContext(Dispatchers.IO) { api.branches() } }
                    .onSuccess {
                        branches = it
                        if (selectedBranch.isBlank()) selectedBranch = it.firstOrNull()?.id.orEmpty()
                    }
            }
            val target = when (notificationRoute) {
                "reception" -> "Reception & Pickup"
                "branch_performance", "weekly_branch_performance" -> "Branch Performance"
                "parent_messages" -> "Parent Messages"
                "parent_attendance" -> if (user.role == "parent") "My Attendance" else "Attendance"
                "parent_child" -> if (user.role == "parent") "My Child" else "Care & Meals"
                "receipts" -> when (user.role) {
                    "parent" -> "My Fees & Slips"
                    "cashier" -> "Cashier POS"
                    else -> "Home"
                }
                "alerts" -> if (admin) "Activity Alerts" else "School Notices"
                else -> "Home"
            }
            loadSection(target)
            onNotificationRouteConsumed()
        }
    }

    LaunchedEffect(user.id) {
        if (canSeeBranches) {
            loading = true
            runCatching { withContext(Dispatchers.IO) { api.branches() } }
                .onSuccess { branches = it; if (selectedBranch.isBlank()) selectedBranch = it.firstOrNull()?.id.orEmpty() }
                .onFailure { error = it.message ?: "Could not load branches." }
            loading = false
            if (admin && notificationRoute.isBlank()) loadSection("Home")
        }
    }

    val menu = buildList {
        add("Home")
        add("Sync")
        if (admin) add("Activity Alerts")
        if (user.role == "parent") add("My Child")
        if (user.role == "parent") add("My Transport")
        if (user.role == "parent") add("My Attendance")
        if (user.role == "parent") add("My Fees & Slips")
        if (user.role == "parent") add("My Credits & Pay Later")
        if (user.role == "parent") add("School Info")
        if (canSeeBranches) add("Branches")
        if (user.role in setOf("owner", "administrator", "branch_manager", "teacher")) add("My Class")
        if (canSeeLearners) add("Learners")
        if (canSeeStaff) add("Staff Accounts")
        if (admin) add("Parent Portal Accounts")
        if (admin || user.role == "accountant") { add("Academic Terms"); add("Term Balances") }
        if (canSeeAttendance) add("Attendance")
        if (user.role in setOf("owner", "administrator", "branch_manager", "teacher", "parent")) add("School Notices")
        if (user.role in setOf("owner", "administrator", "branch_manager", "teacher")) add("Care & Meals")
        if (user.role in setOf("owner", "administrator", "branch_manager", "teacher")) add("Lesson Planner")
        if (user.role in setOf("owner", "administrator", "branch_manager", "teacher")) add("Lesson Schedule")
        if (user.role in setOf("owner", "administrator", "teacher", "parent")) add("Parent Messages")
        if (canSeePerformance) add("Branch Performance")
        if (user.role in setOf("owner", "administrator", "accountant")) add("Reports & Balances")
        if (user.role in setOf("owner", "administrator", "accountant")) add("Financial CSV")
        if (admin) add("Payment Balances")
        if (admin) add("Void Rules")
        if (user.role in setOf("owner", "administrator", "branch_manager", "accountant")) add("Receipt Void Requests")
        if (user.role in setOf("owner", "administrator", "accountant")) add("Expense Management")
        if (user.role in setOf("owner", "administrator", "accountant", "branch_manager")) add("Transport Management")
        if (user.role == "cashier") add("Cashier POS")
        if (user.role == "cashier") add("Cash-Up")
        if (user.role in setOf("owner", "administrator", "accountant", "cashier")) add("Fee Credits & Pay Later")
        if (admin || user.role in setOf("receptionist", "branch_manager", "teacher")) add("Reception & Pickup")
    }

    Column(Modifier.fillMaxSize().background(Surface)) {
        Row(Modifier.fillMaxWidth().background(Plum).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Image(painterResource(R.drawable.tinytoes_logo), "Tiny Toes official school logo", Modifier.size(46.dp).clip(androidx.compose.foundation.shape.CircleShape))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Tiny Toes Daycare & Pre-School", color = Color.White, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.titleMedium)
                Text("Where Little Minds Grow", color = Color(0xFFFCE7E7), style = MaterialTheme.typography.bodySmall, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
            }
        }
        Row(Modifier.fillMaxWidth().background(Color.White).horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            menu.forEach { item ->
                TextButton(onClick = { scope.launch { loadSection(item) } }) {
                    Text(item, color = if (section == item) Plum else Muted, fontWeight = if (section == item) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(if (section == "Home") "Welcome, ${user.name}" else section, color = DeepPlum, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("${user.role.replaceFirstChar { it.uppercase() }} workspace", color = Muted)
            if (canSeeBranches && branches.isNotEmpty()) {
                Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(14.dp)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(if (admin) "Branch selector" else "Assigned branch", color = DeepPlum, fontWeight = FontWeight.Bold)
                        branches.forEach { branch ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(branch.name, color = Color(0xFF18181B), fontWeight = FontWeight.SemiBold)
                                    Text(branch.status, color = Muted, style = MaterialTheme.typography.labelSmall)
                                }
                                if (admin) {
                                    TextButton(onClick = { selectedBranch = branch.id }) {
                                        Text(if (selectedBranch == branch.id) "Selected" else "Select")
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (section == "Home") {
                if (admin) {
                    val activeLearners = learners.count { it.status.equals("active", true) }
                    val activeStaff = staff.count { it.active }
                    val validReceipts = managementRows.filter { it.first == "receipt" && it.second.optString("status") != "Voided" }
                    val expenses = managementRows.filter { it.first == "expense" }
                    val incomeCents = validReceipts.sumOf { it.second.optLong("totalCents", it.second.optLong("amount_minor")) }
                    val expenseCents = expenses.sumOf { it.second.optLong("amountCents", it.second.optLong("amount_minor")) }
                    Text("Management Overview", color = DeepPlum, fontWeight = FontWeight.Bold)
                    Text("School activity snapshot for " + (branches.firstOrNull { it.id == selectedBranch }?.name ?: "all accessible branches"), color = Muted, style = MaterialTheme.typography.bodySmall)
                    NativeInfoCard("Active learners", activeLearners.toString())
                    NativeInfoCard("Active staff accounts", activeStaff.toString())
                    NativeInfoCard("Recorded income", "$" + "%.2f".format(incomeCents / 100.0) + "\n" + validReceipts.size + " valid receipts")
                    NativeInfoCard("Recorded expenses", "$" + "%.2f".format(expenseCents / 100.0) + "\n" + expenses.size + " entries")
                    NativeInfoCard("Reception activity", managementRows.count { it.first == "reception_record" }.toString() + " synced records")
                    NativeInfoCard("Fee credits / pay-later", managementRows.count { it.first == "fee_credit" } .toString() + " fee credits • " + managementRows.count { it.first == "credit_account" } + " accounts")
                    Button(onClick = { scope.launch { loadSection("Home") } }, enabled = !loading) { Text("Refresh management overview") }
                }
                Text("Your school workspace", color = DeepPlum, fontWeight = FontWeight.Bold)
                menu.filter { it != "Home" }.forEach { item ->
                    Card(
                        onClick = { scope.launch { loadSection(item) } },
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = Color.White),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Row(Modifier.fillMaxWidth().padding(18.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(item, color = DeepPlum, fontWeight = FontWeight.SemiBold)
                            Text("Open", color = Plum)
                        }
                    }
                }
            } else if (section == "Branches") {
                branches.forEach { branch ->
                    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(14.dp)) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(branch.name, color = DeepPlum, fontWeight = FontWeight.Bold)
                            Text("${branch.address}\n${branch.phone}\n${branch.email}\nStatus: ${branch.status}", color = Muted)
                            if (admin) {
                                OutlinedButton(onClick = {
                                    scope.launch {
                                        loading = true
                                        error = ""
                                        try {
                                            val nextStatus = if (branch.status.equals("active", true)) "inactive" else "active"
                                            withContext(Dispatchers.IO) { api.updateBranch(branch.id, org.json.JSONObject().put("status", nextStatus)) }
                                            branches = withContext(Dispatchers.IO) { api.branches() }
                                        } catch (e: Exception) { error = e.message ?: "Could not update branch status." }
                                        loading = false
                                    }
                                }, enabled = !loading) { Text(if (branch.status.equals("active", true)) "Deactivate branch" else "Reactivate branch") }
                            }
                        }
                    }
                }
                Text("Branch records are retained. Deactivation does not delete historical school records.", color = Muted, style = MaterialTheme.typography.bodySmall)
            } else if (section == "Payment Balances") {
                val validReceipts = paymentBalanceRows.map { it.second }
                val total = validReceipts.sumOf { it.optLong("totalCents", it.optLong("amount_minor")) }
                val virtual = validReceipts.filter { !it.optString("paymentMethod", "Cash").equals("Cash", true) }
                val virtualTotal = virtual.sumOf { it.optLong("totalCents", it.optLong("amount_minor")) }
                Text("Payment Methods & Branch Balances", color = DeepPlum, fontWeight = FontWeight.Bold)
                Text("School-recorded collections only. These are not live balances fetched from EcoCash, banks or payment providers.", color = Muted, style = MaterialTheme.typography.bodySmall)
                NativeInfoCard("All recorded collections", "$" + "%.2f".format(total / 100.0) + "\n" + validReceipts.size + " valid receipts")
                NativeInfoCard("Non-cash / virtual methods", "$" + "%.2f".format(virtualTotal / 100.0) + "\n" + virtual.size + " receipts")
                val methods = (listOf("Cash", "EcoCash", "Bank/Swipe") + validReceipts.map { it.optString("paymentMethod").ifBlank { "Cash" } }).distinct()
                Text("Collections by payment method", color = DeepPlum, fontWeight = FontWeight.Bold)
                methods.forEach { method ->
                    val rows = validReceipts.filter { it.optString("paymentMethod").ifBlank { "Cash" }.equals(method, true) }
                    val amount = rows.sumOf { it.optLong("totalCents", it.optLong("amount_minor")) }
                    NativeInfoCard(method, "$" + "%.2f".format(amount / 100.0) + "\n" + rows.size + " receipts")
                }
                Text("Balances by branch", color = DeepPlum, fontWeight = FontWeight.Bold)
                val visibleBranches = branches.filter { it.status.equals("active", true) && (selectedBranch.isBlank() || selectedBranch == "all" || it.id == selectedBranch) }
                visibleBranches.forEach { branch ->
                    val rows = validReceipts.filter { it.optString("_branch_id").ifBlank { it.optString("branchId") }.equals(branch.id, true) }
                    val amount = rows.sumOf { it.optLong("totalCents", it.optLong("amount_minor")) }
                    NativeInfoCard(branch.name, "$" + "%.2f".format(amount / 100.0) + "\n" + rows.size + " valid receipts")
                    methods.forEach { method ->
                        val methodRows = rows.filter { it.optString("paymentMethod").ifBlank { "Cash" }.equals(method, true) }
                        if (methodRows.isNotEmpty()) {
                            val methodAmount = methodRows.sumOf { it.optLong("totalCents", it.optLong("amount_minor")) }
                            Text("  " + method + ": $" + "%.2f".format(methodAmount / 100.0) + " (" + methodRows.size + " receipts)", color = Muted, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (validReceipts.isEmpty()) Text("No valid synced receipts were found for this branch scope.", color = Muted)
                Button(onClick = { scope.launch { loadSection("Payment Balances") } }, enabled = !loading) { Text("Refresh payment balances") }
            } else if (section == "Reports & Balances") {
                val expenses = reportRows.filter { it.first == "expense" }
                val receipts = reportRows.filter { it.first == "receipt" && it.second.optString("status") != "Voided" }
                val feeCredits = reportRows.filter { it.first == "fee_credit" }
                val payLater = reportRows.filter { it.first == "credit_account" }
                val expenseCents = expenses.sumOf { it.second.optLong("amountCents", it.second.optLong("amount_minor")) }
                val receiptCents = receipts.sumOf { it.second.optLong("totalCents", it.second.optLong("amount_minor")) }
                val feeOutstanding = feeCredits.sumOf { it.second.optLong("remainingCents") }
                val payLaterOutstanding = payLater.sumOf { it.second.optLong("outstandingCents") }
                Text("Financial snapshot", color = DeepPlum, fontWeight = FontWeight.Bold)
                Text("Figures use synced records available to your account. Pending offline entries are excluded.", color = Muted, style = MaterialTheme.typography.bodySmall)
                NativeInfoCard("Recorded receipts", "$" + "%.2f".format(receiptCents / 100.0) + "\n" + receipts.size + " receipt records")
                NativeInfoCard("Recorded expenses", "$" + "%.2f".format(expenseCents / 100.0) + "\n" + expenses.size + " expense records")
                NativeInfoCard("Fee credit remaining", "$" + "%.2f".format(feeOutstanding / 100.0) + "\n" + feeCredits.size + " fee-credit records")
                NativeInfoCard("Pay-later outstanding", "$" + "%.2f".format(payLaterOutstanding / 100.0) + "\n" + payLater.size + " accounts")
                Button(onClick = { scope.launch { loadSection("Reports & Balances") } }, enabled = !loading) { Text("Refresh report") }
            } else if (section == "Term Balances") {
                Text("Term balances and arrears", color = DeepPlum, fontWeight = FontWeight.Bold)
                OutlinedTextField(value = balanceYear, onValueChange = { balanceYear = it.filter(Char::isDigit).take(4) }, label = { Text("Academic year") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (1..3).forEach { term -> FilterChip(selected = balanceTerm == term.toString(), onClick = { balanceTerm = term.toString() }, label = { Text("Term $term") }) }
                }
                val chosenYear = balanceYear.toIntOrNull() ?: 0
                val chosenTerm = balanceTerm.toIntOrNull() ?: 0
                val learnerRows = termBalanceRows.filter { it.first == "learner" }.mapNotNull { (_, data) ->
                    val id = data.optString("id").ifBlank { data.optString("_record_id") }
                    val name = data.optString("name").ifBlank { data.optString("full_name") }
                    if (id.isBlank() || name.isBlank()) null else {
                        val schedules = data.optJSONObject("termFeesByPeriod")
                        val schedule = schedules?.optJSONObject("$chosenYear-T$chosenTerm")
                        val category = schedule?.optJSONObject("categoryFeesCents")
                        val expected = if (category != null) {
                            listOf("schoolFees", "uniforms", "registrations", "meals", "sportsFee").sumOf { category.optLong(it) }
                        } else schedule?.optLong("termFeeCents", 0L) ?: 0L
                        val paid = termBalanceRows.filter { it.first == "receipt" }.sumOf { (type, receipt) ->
                            val sameLearner = receipt.optString("learnerId") == id
                            val hasTerm = receipt.optInt("academicYear") > 0 && receipt.optInt("academicTerm") in 1..3
                            val sameTerm = hasTerm && receipt.optInt("academicYear") == chosenYear && receipt.optInt("academicTerm") == chosenTerm
                            if (sameLearner && sameTerm && receipt.optString("status") != "Voided") receipt.optLong("totalCents", receipt.optLong("amount_minor")) else 0L
                        }
                        val credits = termBalanceRows.filter { it.first == "fee_credit" }.sumOf { (_, credit) ->
                            if (credit.optString("learnerId") == id && credit.optInt("academicYear") == chosenYear && credit.optInt("academicTerm") == chosenTerm) credit.optLong("appliedCents") else 0L
                        }
                        Triple(name, expected, paid + credits)
                    }
                }
                val configured = learnerRows.filter { it.second > 0L }
                val totalExpected = configured.sumOf { it.second }
                val totalPaid = configured.sumOf { it.third }
                NativeInfoCard("Configured term fees", "$" + "%.2f".format(totalExpected / 100.0))
                NativeInfoCard("Payments and applied credits", "$" + "%.2f".format(totalPaid / 100.0))
                val unallocatedReceiptCents = termBalanceRows.filter { it.first == "receipt" }.sumOf { (_, receipt) ->
                    val hasTerm = receipt.optInt("academicYear") > 0 && receipt.optInt("academicTerm") in 1..3
                    if (!hasTerm && receipt.optString("status") != "Voided") receipt.optLong("totalCents", receipt.optLong("amount_minor")) else 0L
                }
                NativeInfoCard("Receipts awaiting term allocation", "$" + "%.2f".format(unallocatedReceiptCents / 100.0))
                NativeInfoCard("Outstanding balances", "$" + "%.2f".format((configured.sumOf { (it.second - it.third).coerceAtLeast(0L) }) / 100.0))
                Text("Learner balances", color = DeepPlum, fontWeight = FontWeight.Bold)
                learnerRows.forEach { (name, expected, paid) ->
                    if (expected > 0L) NativeInfoCard(name, "Expected: $" + "%.2f".format(expected / 100.0) + "\nPaid/credited: $" + "%.2f".format(paid / 100.0) + "\nBalance: $" + "%.2f".format((expected - paid).coerceAtLeast(0L) / 100.0))
                    else NativeInfoCard(name, "No fee schedule configured for $chosenYear Term $chosenTerm.")
                }
                if (learnerRows.isEmpty()) Text("No learner records were returned for this branch.", color = Muted)
                Text("Only receipts explicitly assigned to this academic year and term are included in term arrears. Unassigned receipts are shown separately and are not silently allocated to the selected term.", color = Muted, style = MaterialTheme.typography.bodySmall)
            } else if (section == "Academic Terms") {
                Text("Active academic period", color = DeepPlum, fontWeight = FontWeight.Bold)
                OutlinedTextField(value = academicYearInput, onValueChange = { academicYearInput = it.filter(Char::isDigit).take(4) }, label = { Text("Academic year") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (1..3).forEach { term ->
                        FilterChip(selected = academicTermInput == term.toString(), onClick = { academicTermInput = term.toString() }, label = { Text("Term $term") })
                    }
                }
                Divider(color = Border)
                Text("Set learner term fee schedule", color = DeepPlum, fontWeight = FontWeight.Bold)
                var learnerMenuExpanded by remember { mutableStateOf(false) }
                Box {
                    OutlinedButton(onClick = { learnerMenuExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(learners.firstOrNull { it.id == academicLearnerId }?.fullName ?: "Choose active learner")
                    }
                    DropdownMenu(expanded = learnerMenuExpanded, onDismissRequest = { learnerMenuExpanded = false }) {
                        learners.filter { it.status.equals("active", true) && it.branchId == (if (admin) selectedBranch else user.branchId) }.forEach { learner ->
                            DropdownMenuItem(text = { Text(learner.fullName) }, onClick = { academicLearnerId = learner.id; learnerMenuExpanded = false })
                        }
                    }
                }
                val feeLabels = listOf("School fees", "Uniforms", "Registration", "Meals", "Sports fee")
                feeLabels.forEachIndexed { index, label ->
                    OutlinedTextField(value = academicFeeInputs[index], onValueChange = { value -> academicFeeInputs = academicFeeInputs.toMutableList().also { it[index] = value.filter { c -> c.isDigit() || c == '.' }.take(10) } }, label = { Text("$label (USD)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                }
                Button(onClick = {
                    scope.launch {
                        loading = true
                        error = ""
                        academicMessage = ""
                        try {
                            val year = academicYearInput.toInt()
                            val term = academicTermInput.toInt()
                            require(year in 2026..2100 && term in 1..3) { "Choose a valid academic year and term." }
                            val learner = learners.firstOrNull { it.id == academicLearnerId && it.status.equals("active", true) } ?: throw IllegalArgumentException("Choose an active learner.")
                            val branchId = learner.branchId ?: selectedBranch
                            require(branchId.isNotBlank()) { "Learner branch is missing." }
                            val cents = academicFeeInputs.map { raw -> java.math.BigDecimal(raw.ifBlank { "0" }).multiply(java.math.BigDecimal(100)).setScale(0, java.math.RoundingMode.HALF_UP).longValueExact().also { require(it >= 0) } }
                            val categories = org.json.JSONObject().put("schoolFees", cents[0]).put("uniforms", cents[1]).put("registrations", cents[2]).put("meals", cents[3]).put("sportsFee", cents[4])
                            val total = cents.sum()
                            val data = org.json.JSONObject(academicRecords[learner.id]?.toString() ?: "{}")
                                .put("id", learner.id).put("name", learner.fullName).put("full_name", learner.fullName).put("branchId", branchId).put("branch_id", branchId).put("group", learner.className ?: "")
                            val schedules = data.optJSONObject("termFeesByPeriod") ?: org.json.JSONObject()
                            val key = "$year-T$term"
                            val previous = schedules.optJSONObject(key) ?: org.json.JSONObject()
                            previous.put("termFeeCents", total).put("categoryFeesCents", categories)
                            schedules.put(key, previous)
                            data.put("termFeesByPeriod", schedules)
                            withContext(Dispatchers.IO) { TinyToesOfflineRepository(context).enqueue("learner", learner.id, branchId, data = data) }
                            academicRecords = academicRecords + (learner.id to data)
                            academicMessage = "Fee schedule saved locally and queued for secure sync. Total: $" + "%.2f".format(total / 100.0)
                        } catch (e: Exception) { error = e.message ?: "Could not save the term schedule." }
                        loading = false
                    }
                }, enabled = !loading && academicLearnerId.isNotBlank()) { Text("Save term fee schedule") }
                if (academicMessage.isNotBlank()) Text(academicMessage, color = Color(0xFF047857))
                Text("Schedules are saved against the selected learner and year/term. Existing receipts and payments are not changed.", color = Muted, style = MaterialTheme.typography.bodySmall)
            } else if (section == "Expense Management") {
                Text("Record an expense", color = DeepPlum, fontWeight = FontWeight.Bold)
                OutlinedTextField(value = expenseDate, onValueChange = { expenseDate = it }, label = { Text("Date (YYYY-MM-DD)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = expenseDescription, onValueChange = { expenseDescription = it }, label = { Text("Description") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = expenseCategory, onValueChange = { expenseCategory = it }, label = { Text("Category") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = expenseAmount, onValueChange = { expenseAmount = it.filter { ch -> ch.isDigit() || ch == '.' }.take(12) }, label = { Text("Amount (USD)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                Button(onClick = {
                    scope.launch {
                        loading = true
                        error = ""
                        expenseMessage = ""
                        try {
                            val branchId = if (admin) selectedBranch else user.branchId.orEmpty()
                            require(branchId.isNotBlank()) { "Choose a branch first." }
                            require(runCatching { java.time.LocalDate.parse(expenseDate) }.isSuccess) { "Enter a real date as YYYY-MM-DD." }
                            require(expenseDescription.isNotBlank() && expenseCategory.isNotBlank()) { "Enter both an expense description and category." }
                            val amountCents = java.math.BigDecimal(expenseAmount).movePointRight(2).setScale(0, java.math.RoundingMode.HALF_UP).longValueExact()
                            require(amountCents > 0) { "Enter an amount greater than zero." }
                            val recordId = java.util.UUID.randomUUID().toString()
                            val data = org.json.JSONObject().put("date", expenseDate).put("description", expenseDescription.trim()).put("category", expenseCategory.trim()).put("amountCents", amountCents).put("branchId", branchId)
                            withContext(Dispatchers.IO) { TinyToesOfflineRepository(context).enqueue("expense", recordId, branchId, data = data) }
                            expenseRows = listOf(org.json.JSONObject(data.toString()).put("_record_id", recordId).put("_branch_id", branchId)) + expenseRows
                            expenseDescription = ""
                            expenseCategory = ""
                            expenseAmount = ""
                            expenseMessage = "Expense saved on this device and queued for secure sync."
                        } catch (e: Exception) { error = e.message ?: "Could not save expense." }
                        loading = false
                    }
                }, enabled = !loading && expenseDescription.isNotBlank() && expenseAmount.isNotBlank()) { Text("Save expense") }
                if (expenseMessage.isNotBlank()) Text(expenseMessage, color = Color(0xFF047857))
                Text("Expense report", color = DeepPlum, fontWeight = FontWeight.Bold)
                OutlinedTextField(value = expenseFromDate, onValueChange = { expenseFromDate = it }, label = { Text("From date (YYYY-MM-DD)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = expenseToDate, onValueChange = { expenseToDate = it }, label = { Text("To date (YYYY-MM-DD)") }, modifier = Modifier.fillMaxWidth())
                val validRange = runCatching {
                    !java.time.LocalDate.parse(expenseFromDate).isAfter(java.time.LocalDate.parse(expenseToDate))
                }.getOrDefault(false)
                val filteredExpenses = if (validRange) expenseRows.filter {
                    val date = it.optString("date")
                    date >= expenseFromDate && date <= expenseToDate
                } else emptyList()
                val filteredExpenseCents = filteredExpenses.sumOf { it.optLong("amountCents", it.optLong("amount_minor", 0L)) }
                if (!validRange) Text("Enter a valid date range.", color = Color(0xFFB42318))
                else NativeInfoCard("Total expenses", "$" + "%.2f".format(filteredExpenseCents / 100.0) + "\\n" + filteredExpenses.size + " entries • " + expenseFromDate + " to " + expenseToDate)
                Button(onClick = {
                    if (validRange) {
                        pendingPdfRange = expenseFromDate to expenseToDate
                        pdfLauncher.launch("TinyToes_Expenses_${expenseFromDate}_to_${expenseToDate}.pdf")
                    }
                }, enabled = validRange && !loading) { Text("Download PDF report") }
                if (pdfExportMessage.isNotBlank()) Text(pdfExportMessage, color = Muted)
                Text("Expense entries in selected period", color = DeepPlum, fontWeight = FontWeight.Bold)
                filteredExpenses.forEach { row ->
                    val cents = row.optLong("amountCents", row.optLong("amount_minor", 0L))
                    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(12.dp)) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(row.optString("description").ifBlank { "Expense" }, color = DeepPlum, fontWeight = FontWeight.SemiBold)
                            Text(row.optString("date") + " • " + row.optString("category") + "\n$" + "%.2f".format(cents / 100.0), color = Muted, style = MaterialTheme.typography.bodySmall)
                            if (row.optString("_record_id").isNotBlank()) {
                                TextButton(onClick = { pendingExpenseDelete = row }) { Text("Delete expense", color = Color(0xFFB42318)) }
                            }
                        }
                    }
                }
                if (pendingExpenseDelete != null) {
                    AlertDialog(
                        onDismissRequest = { pendingExpenseDelete = null },
                        title = { Text("Delete expense?") },
                        text = { Text("This expense will be marked for deletion and synced to the school system when a connection is available.") },
                        confirmButton = {
                            TextButton(onClick = {
                                val selected = pendingExpenseDelete
                                pendingExpenseDelete = null
                                if (selected != null) scope.launch {
                                    loading = true
                                    try {
                                        val recordId = selected.optString("_record_id")
                                        val branchId = selected.optString("_branch_id").ifBlank { if (admin) selectedBranch else user.branchId.orEmpty() }
                                        require(recordId.isNotBlank() && branchId.isNotBlank()) { "The expense record could not be identified." }
                                        withContext(Dispatchers.IO) { TinyToesOfflineRepository(context).enqueue("expense", recordId, branchId, action = "delete") }
                                        expenseRows = expenseRows.filterNot { it.optString("_record_id") == recordId }
                                        expenseMessage = "Expense deletion queued for secure sync."
                                    } catch (e: Exception) { error = e.message ?: "Could not delete expense." }
                                    loading = false
                                }
                            }) { Text("Delete", color = Color(0xFFB42318)) }
                        },
                        dismissButton = { TextButton(onClick = { pendingExpenseDelete = null }) { Text("Cancel") } }
                    )
                }
                if (filteredExpenses.isEmpty()) Text("No expense entries in this date range.", color = Muted)
            } else if (section == "Transport Management") {
                val transportBranch = if (admin) selectedBranch.takeIf { it.isNotBlank() && it != "all" } else user.branchId
                val transportLearners = learners.filter { it.status.equals("active", true) && it.branchId == transportBranch }
                Text("Add a learner transport service", color = DeepPlum, fontWeight = FontWeight.Bold)
                Text("Link each service to a learner so the correct parent account can see route and pickup information.", color = Muted, style = MaterialTheme.typography.bodySmall)
                Box {
                    OutlinedButton(onClick = { transportLearnerPickerExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(transportLearners.firstOrNull { it.id == transportLearnerId }?.fullName ?: "Select active learner")
                    }
                    DropdownMenu(expanded = transportLearnerPickerExpanded, onDismissRequest = { transportLearnerPickerExpanded = false }) {
                        transportLearners.forEach { learner ->
                            DropdownMenuItem(text = { Text(learner.fullName + " • " + (learner.className ?: "")) }, onClick = { transportLearnerId = learner.id; transportLearnerPickerExpanded = false })
                        }
                    }
                }
                OutlinedTextField(value = transportDate, onValueChange = { transportDate = it }, label = { Text("Service date (YYYY-MM-DD)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = transportRouteName, onValueChange = { transportRouteName = it.take(120) }, label = { Text("Route or service name") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = transportVehicle, onValueChange = { transportVehicle = it.take(100) }, label = { Text("Vehicle / registration (optional)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = transportDriver, onValueChange = { transportDriver = it.take(120) }, label = { Text("Driver / contact (optional)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = transportPickupTime, onValueChange = { transportPickupTime = it.take(20) }, label = { Text("Pickup time (optional)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = transportDropoffTime, onValueChange = { transportDropoffTime = it.take(20) }, label = { Text("Drop-off time (optional)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = transportDetails, onValueChange = { transportDetails = it.take(1000) }, label = { Text("Details (optional)") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                Button(onClick = {
                    scope.launch {
                        loading = true
                        error = ""
                        transportMessage = ""
                        try {
                            val branchId = transportBranch.orEmpty()
                            require(branchId.isNotBlank()) { "Select one branch before adding transport." }
                            require(transportLearners.any { it.id == transportLearnerId }) { "Select an active learner in this branch." }
                            require(runCatching { java.time.LocalDate.parse(transportDate) }.isSuccess) { "Enter a valid service date." }
                            require(transportRouteName.isNotBlank()) { "Enter a route or service name." }
                            val payload = org.json.JSONObject()
                                .put("routeName", transportRouteName.trim())
                                .put("date", transportDate)
                                .put("learnerId", transportLearnerId)
                                .put("vehicle", transportVehicle.trim())
                                .put("driver", transportDriver.trim())
                                .put("pickupTime", transportPickupTime.trim())
                                .put("dropoffTime", transportDropoffTime.trim())
                                .put("details", transportDetails.trim())
                                .put("branchId", branchId)
                            withContext(Dispatchers.IO) {
                                TinyToesOfflineRepository(context).enqueue("transport", java.util.UUID.randomUUID().toString(), branchId, data = payload)
                            }
                            transportRouteName = ""
                            transportVehicle = ""
                            transportDriver = ""
                            transportPickupTime = ""
                            transportDropoffTime = ""
                            transportDetails = ""
                            transportMessage = "Transport entry saved on this device and queued for secure sync."
                        } catch (e: Exception) {
                            error = e.message ?: "Could not save transport entry."
                        }
                        loading = false
                    }
                }, enabled = !loading && transportLearnerId.isNotBlank() && transportRouteName.isNotBlank()) { Text("Save transport entry") }
                if (transportMessage.isNotBlank()) Text(transportMessage, color = Color(0xFF047857))
                Text("Recent transport entries", color = DeepPlum, fontWeight = FontWeight.Bold)
                transportRows.forEach { row ->
                    val learnerName = learners.firstOrNull { it.id == row.optString("learnerId") }?.fullName
                    NativeInfoCard(
                        row.optString("routeName").ifBlank { row.optString("name").ifBlank { "Transport service" } },
                        listOfNotNull(
                            learnerName?.let { "Learner: " + it },
                            row.optString("date").takeIf { it.isNotBlank() }?.let { "Date: " + it },
                            row.optString("vehicle").takeIf { it.isNotBlank() }?.let { "Vehicle: " + it },
                            row.optString("driver").takeIf { it.isNotBlank() }?.let { "Driver: " + it },
                            row.optString("pickupTime").takeIf { it.isNotBlank() }?.let { "Pickup: " + it },
                            row.optString("dropoffTime").takeIf { it.isNotBlank() }?.let { "Drop-off: " + it },
                            row.optString("details").takeIf { it.isNotBlank() }
                        ).joinToString("\\n")
                    )
                }
                if (transportRows.isEmpty()) Text("No synced transport entries are available yet.", color = Muted)
            } else if (section == "Sync") {
                Text("Offline data and synchronisation", color = DeepPlum, fontWeight = FontWeight.Bold)
                Text("Your changes are saved on this device first. When a connection is available, Tiny Toes sends pending changes to the existing school server and refreshes the local cache.", color = Muted, style = MaterialTheme.typography.bodySmall)
                NativeMetricCard("Pending operations", syncPendingCount.toString(), Modifier.fillMaxWidth())
                NativeInfoCard("Last successful server sync", syncLastSuccess.ifBlank { "No completed sync recorded on this device yet." })
                if (syncMessage.isNotBlank()) Text(syncMessage, color = Plum)
                Button(onClick = {
                    TinyToesSync.syncNow(context)
                    syncMessage = "Sync requested. Pending changes will be retained until the server accepts them."
                }, enabled = !loading) { Text("Sync now") }
                Button(onClick = { scope.launch { loadSection("Sync") } }, enabled = !loading) { Text("Refresh sync status") }
            } else if (section == "Financial CSV") {
                val validRange = runCatching {
                    java.time.LocalDate.parse(ledgerFromDate) <= java.time.LocalDate.parse(ledgerToDate)
                }.getOrDefault(false)
                val filteredLedger = ledgerRows.filter { (_, row) ->
                    val date = row.optString("date").ifBlank { row.optString("createdAt").take(10) }
                    date >= ledgerFromDate && date <= ledgerToDate
                }
                Text("Financial ledger CSV export", color = DeepPlum, fontWeight = FontWeight.Bold)
                Text("Exports synced financial records for the selected date range. This is a financial ledger export, not the server's internal audit log.", color = Muted, style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(value = ledgerFromDate, onValueChange = { ledgerFromDate = it }, label = { Text("From date (YYYY-MM-DD)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = ledgerToDate, onValueChange = { ledgerToDate = it }, label = { Text("To date (YYYY-MM-DD)") }, modifier = Modifier.fillMaxWidth())
                NativeInfoCard("Records in range", if (validRange) filteredLedger.size.toString() else "Invalid date range")
                if (ledgerMessage.isNotBlank()) Text(ledgerMessage, color = Plum)
                Button(onClick = {
                    if (!validRange) {
                        ledgerMessage = "Enter valid dates and make sure the start date is not after the end date."
                    } else {
                        val csvRows = mutableListOf(listOf("Type", "Date", "Branch", "Record ID", "Description", "Amount USD", "Payment Method", "Status", "Recorded By"))
                        filteredLedger.forEach { (type, row) ->
                            val date = row.optString("date").ifBlank { row.optString("createdAt").take(10) }
                            val branchName = branches.firstOrNull { it.id == row.optString("_branch_id") }?.name.orEmpty()
                            val description = row.optString("description").ifBlank { row.optString("routeName").ifBlank { row.optString("receivedFrom") } }
                            val cents = when (type) {
                                "receipt" -> row.optLong("totalCents", row.optLong("amount_minor"))
                                "expense", "expense_recovery" -> row.optLong("amountCents", row.optLong("amount_minor"))
                                "fee_credit" -> row.optLong("remainingCents")
                                "credit_account" -> row.optLong("outstandingCents")
                                else -> 0L
                            }
                            csvRows.add(listOf(type, date, branchName, row.optString("_record_id"), description, "%.2f".format(cents / 100.0), row.optString("paymentMethod"), row.optString("status"), row.optString("recordedBy")))
                        }
                        fun csvCell(value: String): String = "\"" + value.replace("\"", "\"\"") + "\""
                        pendingCsvContent = csvRows.joinToString("\\n") { row -> row.joinToString(",") { csvCell(it) } }
                        csvLauncher.launch("tinytoes-financial-ledger-" + ledgerFromDate + "-to-" + ledgerToDate + ".csv")
                    }
                }, enabled = !loading && validRange) { Text("Download financial CSV") }
                Button(onClick = { scope.launch { loadSection("Financial CSV") } }, enabled = !loading) { Text("Refresh financial records") }
            } else if (section == "Void Rules") {
                Text("Receipt void approval rules", color = DeepPlum, fontWeight = FontWeight.Bold)
                Text("Set the maximum receipt amount eligible for automatic approval. Only the first void request per cashier per day can be auto-approved; all other requests require an authorised administrator or branch manager to review.", color = Muted, style = MaterialTheme.typography.bodySmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = !voidSettingsUnlimited, onClick = { voidSettingsUnlimited = false; unlimitedVoidConfirmed = false })
                    Text("Set automatic approval limit", color = Ink)
                }
                if (!voidSettingsUnlimited) {
                    OutlinedTextField(value = voidSettingsLimitInput, onValueChange = { voidSettingsLimitInput = it.filter { ch -> ch.isDigit() || ch == '.' }.take(14) }, label = { Text("Automatic approval limit (USD)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                    Text("Use 0.00 to require manual review for every positive receipt amount.", color = Muted, style = MaterialTheme.typography.bodySmall)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = voidSettingsUnlimited, onClick = { voidSettingsUnlimited = true; unlimitedVoidConfirmed = false })
                    Text("Unlimited automatic approval", color = Ink)
                }
                if (voidSettingsUnlimited) {
                    NativeInfoCard("Important", "Unlimited mode can auto-approve the first void request per cashier per day, regardless of amount. Use it only if this is the school's approved policy.")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = unlimitedVoidConfirmed, onCheckedChange = { unlimitedVoidConfirmed = it })
                        Text("I confirm first-request-per-day unlimited auto-approval is authorised.", color = Ink)
                    }
                }
                if (voidSettingsMessage.isNotBlank()) Text(voidSettingsMessage, color = Plum)
                Button(onClick = {
                    scope.launch {
                        loading = true
                        try {
                            val limit = if (voidSettingsUnlimited) null else {
                                val cents = java.math.BigDecimal(voidSettingsLimitInput.trim())
                                    .multiply(java.math.BigDecimal(100))
                                    .setScale(0, java.math.RoundingMode.HALF_UP)
                                    .longValueExact()
                                require(cents in 0L..100000000L) { "Enter a limit between \$0.00 and \$1,000,000.00." }
                                cents
                            }
                            withContext(Dispatchers.IO) { api.updateVoidSettings(limit) }
                            voidSettingsMessage = "Receipt void rules saved."
                        } catch (e: Exception) {
                            voidSettingsMessage = e.message ?: "Could not save receipt void rules."
                        }
                        loading = false
                    }
                }, enabled = !loading && (if (voidSettingsUnlimited) unlimitedVoidConfirmed else voidSettingsLimitInput.isNotBlank())) { Text("Save void rules") }
                Button(onClick = { scope.launch { loadSection("Void Rules") } }, enabled = !loading) { Text("Refresh void rules") }
            } else if (section == "Receipt Void Requests") {
                val canDecideVoid = user.role in setOf("owner", "administrator", "branch_manager")
                Text("Receipt void requests", color = DeepPlum, fontWeight = FontWeight.Bold)
                Text(if (canDecideVoid) "Review pending cashier requests. Approving a request marks the receipt void; rejecting it keeps the receipt valid." else "Read-only list of receipt void requests for school oversight.", color = Muted, style = MaterialTheme.typography.bodySmall)
                if (canDecideVoid) {
                    OutlinedTextField(value = voidDecisionReason, onValueChange = { voidDecisionReason = it.take(500) }, label = { Text("Decision note (optional)") }, modifier = Modifier.fillMaxWidth())
                }
                if (voidRequestMessage.isNotBlank()) Text(voidRequestMessage, color = Plum)
                if (voidRequestRows.isEmpty()) NativeInfoCard("No receipt void requests", "There are no requests available for this account.")
                voidRequestRows.forEach { request ->
                    val receipt = request.optJSONObject("receipt") ?: org.json.JSONObject()
                    val status = request.optString("status").ifBlank { "pending" }
                    val amount = request.optLong("amount_minor", receipt.optLong("totalCents"))
                    NativeInfoCard(
                        receipt.optString("receiptNo").ifBlank { receipt.optString("receiptNumber").ifBlank { "Receipt void request" } },
                        listOfNotNull(
                            "Status: " + status,
                            "Cashier: " + request.optString("cashier_name").ifBlank { request.optString("cashierName") },
                            branches.firstOrNull { it.id == request.optString("branch_id") }?.name?.let { "Branch: " + it },
                            "Date: " + request.optString("created_at").take(10),
                            "Amount: $" + "%.2f".format(amount / 100.0),
                            "Reason: " + request.optString("reason"),
                            receipt.optString("receivedFrom").takeIf { it.isNotBlank() }?.let { "Received from: " + it }
                        ).joinToString("\\n")
                    )
                    if (canDecideVoid && status.equals("pending", true)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                scope.launch {
                                    loading = true
                                    runCatching { withContext(Dispatchers.IO) { api.decideVoidRequest(request.optString("id"), true, voidDecisionReason) } }
                                        .onSuccess {
                                            voidDecisionReason = ""
                                            voidRequestMessage = "Void request approved."
                                            loadSection("Receipt Void Requests")
                                        }
                                        .onFailure { voidRequestMessage = it.message ?: "Could not approve void request." }
                                    loading = false
                                }
                            }, enabled = !loading, modifier = Modifier.weight(1f)) { Text("Approve") }
                            OutlinedButton(onClick = {
                                scope.launch {
                                    loading = true
                                    runCatching { withContext(Dispatchers.IO) { api.decideVoidRequest(request.optString("id"), false, voidDecisionReason) } }
                                        .onSuccess {
                                            voidDecisionReason = ""
                                            voidRequestMessage = "Void request rejected."
                                            loadSection("Receipt Void Requests")
                                        }
                                        .onFailure { voidRequestMessage = it.message ?: "Could not reject void request." }
                                    loading = false
                                }
                            }, enabled = !loading, modifier = Modifier.weight(1f)) { Text("Reject") }
                        }
                    }
                }
                Button(onClick = { scope.launch { loadSection("Receipt Void Requests") } }, enabled = !loading) { Text("Refresh void requests") }
            } else if (section == "Activity Alerts") {
                Text("Admin activity alerts", color = DeepPlum, fontWeight = FontWeight.Bold)
                Text("Recent Firebase alerts received on this device about staff and user activity. The school server remains the source of truth for records.", color = Muted, style = MaterialTheme.typography.bodySmall)
                if (activityAlertRows.isEmpty()) NativeInfoCard("No saved alerts", "New activity alerts will appear here when this device receives them.")
                activityAlertRows.forEachIndexed { index, alert ->
                    NativeInfoCard(
                        alert.optString("title").ifBlank { "Tiny Toes alert" },
                        alert.optString("body") + "\\n" + alert.optString("receivedAt")
                    )
                    TextButton(onClick = {
                        val updated = activityAlertRows.filterIndexed { rowIndex, _ -> rowIndex != index }
                        val saved = org.json.JSONArray()
                        updated.forEach { saved.put(it) }
                        context.getSharedPreferences("tinytoes_activity_alerts", android.content.Context.MODE_PRIVATE)
                            .edit().putString("items", saved.toString()).apply()
                        activityAlertRows = updated
                    }) { Text("Delete alert") }
                }
                Button(onClick = { scope.launch { loadSection("Activity Alerts") } }, enabled = !loading) { Text("Refresh activity alerts") }
            } else if (section == "Cash-Up") {
                val cashUpDateValid = runCatching { java.time.LocalDate.parse(cashUpDate); true }.getOrDefault(false)
                val dayReceipts = if (!cashUpDateValid) emptyList() else cashierReceiptRows.filter { receipt ->
                    receipt.optString("date") == cashUpDate &&
                        receipt.optString("recordedBy") == user.name &&
                        receipt.optString("status") != "Voided"
                }
                val totalCents = dayReceipts.sumOf { it.optLong("totalCents", it.optLong("amount_minor")) }
                val cashCents = dayReceipts.filter { it.optString("paymentMethod").equals("Cash", true) }
                    .sumOf { it.optLong("totalCents", it.optLong("amount_minor")) }
                val countedCents = if (cashUpCountedCash.isBlank()) null else runCatching {
                    java.math.BigDecimal(cashUpCountedCash).multiply(java.math.BigDecimal(100)).setScale(0, java.math.RoundingMode.HALF_UP).longValueExact()
                }.getOrNull()
                Text("Daily cashier cash-up", color = DeepPlum, fontWeight = FontWeight.Bold)
                Text("Only receipts recorded by your signed-in cashier account are included. Voided receipts are excluded.", color = Muted, style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(value = cashUpDate, onValueChange = { cashUpDate = it }, label = { Text("Cash-up date (YYYY-MM-DD)") }, modifier = Modifier.fillMaxWidth())
                if (!cashUpDateValid) Text("Enter a valid cash-up date in YYYY-MM-DD format.", color = Plum)
                NativeInfoCard("Receipts recorded", dayReceipts.size.toString())
                NativeInfoCard("Total collections", "$" + "%.2f".format(totalCents / 100.0))
                NativeInfoCard("Cash expected", "$" + "%.2f".format(cashCents / 100.0))
                OutlinedTextField(value = cashUpCountedCash, onValueChange = { cashUpCountedCash = it.filter { ch -> ch.isDigit() || ch == '.' }.take(12) }, label = { Text("Physical cash counted (USD)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                if (countedCents != null) {
                    val variance = countedCents - cashCents
                    NativeInfoCard("Cash variance", (if (variance > 0) "+" else "") + "$" + "%.2f".format(variance / 100.0))
                } else {
                    Text("Enter a valid cash count to calculate the variance.", color = Muted, style = MaterialTheme.typography.bodySmall)
                }
                Text("Collections by payment method", color = DeepPlum, fontWeight = FontWeight.Bold)
                dayReceipts.groupBy { it.optString("paymentMethod").ifBlank { "Unspecified" } }.toSortedMap().forEach { (method, rows) ->
                    val amount = rows.sumOf { it.optLong("totalCents", it.optLong("amount_minor")) }
                    NativeInfoCard(method, "$" + "%.2f".format(amount / 100.0) + " • " + rows.size + " receipt(s)")
                }
                if (dayReceipts.isEmpty()) NativeInfoCard("No receipts for this date", "No non-voided receipts were recorded by your account on this date.")
                Button(onClick = { scope.launch { loadSection("Cash-Up") } }, enabled = !loading) { Text("Refresh cash-up") }
            } else if (section == "Cashier POS") {
                val branchId = user.branchId.orEmpty()
                val activeLearners = learners.filter { it.status.equals("active", true) && it.branchId == branchId }
                Text("Cashier receipts", color = DeepPlum, fontWeight = FontWeight.Bold)
                Text("Issue receipts for payments received in your assigned branch. Receipts are saved locally first and synchronised when a connection is available.", color = Muted, style = MaterialTheme.typography.bodySmall)
                if (activeLearners.isEmpty()) NativeInfoCard("No active learners available", "Refresh when connected or contact the school administrator.")
                else {
                    Box {
                        OutlinedButton(onClick = { cashierLearnerPickerExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(activeLearners.firstOrNull { it.id == cashierLearnerId }?.fullName ?: "Select learner")
                        }
                        DropdownMenu(expanded = cashierLearnerPickerExpanded, onDismissRequest = { cashierLearnerPickerExpanded = false }) {
                            activeLearners.forEach { learner ->
                                DropdownMenuItem(
                                    text = { Text(learner.fullName + " • " + (learner.className ?: "")) },
                                    onClick = { cashierLearnerId = learner.id; cashierLearnerPickerExpanded = false }
                                )
                            }
                        }
                    }
                    OutlinedTextField(value = cashierReceiptDate, onValueChange = { cashierReceiptDate = it }, label = { Text("Payment date (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = cashierReceiptAmount, onValueChange = { cashierReceiptAmount = it.filter { ch -> ch.isDigit() || ch == '.' }.take(12) }, label = { Text("Amount received (USD)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = cashierReceiptPurpose, onValueChange = { cashierReceiptPurpose = it.take(120) }, label = { Text("Payment purpose") }, modifier = Modifier.fillMaxWidth())
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = cashierReceiptAssignTerm, onCheckedChange = { cashierReceiptAssignTerm = it })
                        Text("Assign payment to an academic term", color = Ink)
                    }
                    if (cashierReceiptAssignTerm) {
                        OutlinedTextField(value = cashierReceiptAcademicYear, onValueChange = { cashierReceiptAcademicYear = it.filter(Char::isDigit).take(4) }, label = { Text("Academic year") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            (1..3).forEach { term ->
                                FilterChip(selected = cashierReceiptAcademicTerm == term.toString(), onClick = { cashierReceiptAcademicTerm = term.toString() }, label = { Text("Term $term") })
                            }
                        }
                    }
                    Text("Payment method", color = DeepPlum, fontWeight = FontWeight.SemiBold)
                    listOf("Cash", "EcoCash", "Bank/Swipe", "POS/Card", "Other").forEach { method ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = cashierReceiptMethod == method, onClick = { cashierReceiptMethod = method })
                            Text(method, color = Ink)
                        }
                    }
                    if (cashierReceiptMessage.isNotBlank()) Text(cashierReceiptMessage, color = if (cashierReceiptMessage.startsWith("Receipt ")) Color(0xFF047857) else Color(0xFFB45309))
                    Button(onClick = {
                        scope.launch {
                            loading = true
                            try {
                                val learner = activeLearners.firstOrNull { it.id == cashierLearnerId } ?: error("Select an active learner in your assigned branch.")
                                val date = java.time.LocalDate.parse(cashierReceiptDate)
                                val cents = java.math.BigDecimal(cashierReceiptAmount).movePointRight(2).setScale(0, java.math.RoundingMode.HALF_UP).longValueExact()
                                require(cents > 0L) { "Enter an amount greater than zero." }
                                require(branchId.isNotBlank()) { "Your account has no assigned branch." }
                                require(cashierReceiptPurpose.isNotBlank()) { "Enter the payment purpose." }
                                val id = java.util.UUID.randomUUID().toString()
                                val receiptNo = "TT-" + date.format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE) + "-" + id.take(8).uppercase()
                                val data = org.json.JSONObject()
                                    .put("id", id)
                                    .put("receiptNo", receiptNo)
                                    .put("receiptNumber", receiptNo)
                                    .put("totalCents", cents)
                                    .put("amount_minor", cents)
                                    .put("learnerId", learner.id)
                                    .put("receivedFrom", learner.guardianName ?: learner.fullName)
                                    .put("date", date.toString())
                                    .put("paymentMethod", cashierReceiptMethod)
                                    .put("forText", cashierReceiptPurpose.trim())
                                    .put("description", cashierReceiptPurpose.trim())
                                    .put("status", "Paid")
                                    .put("recordedBy", user.name)
                                if (cashierReceiptAssignTerm) {
                                    val academicYear = cashierReceiptAcademicYear.toIntOrNull() ?: error("Enter a valid academic year.")
                                    val academicTerm = cashierReceiptAcademicTerm.toIntOrNull() ?: error("Choose an academic term.")
                                    require(academicYear in 2026..2100 && academicTerm in 1..3) { "Choose a valid academic year and term." }
                                    data.put("academicYear", academicYear).put("academicTerm", academicTerm)
                                }
                                withContext(Dispatchers.IO) {
                                    TinyToesOfflineRepository(context).enqueue("receipt", id, branchId, data = data)
                                }
                                cashierReceiptRows = listOf(org.json.JSONObject(data.toString()).put("_record_id", id).put("_branch_id", branchId).put("pending_offline", true)) + cashierReceiptRows
                                cashierReceiptAmount = ""
                                cashierReceiptMessage = "Receipt " + receiptNo + " saved and queued for synchronisation."
                            } catch (e: Exception) {
                                cashierReceiptMessage = e.message ?: "Could not issue receipt."
                            }
                            loading = false
                        }
                    }, enabled = !loading && cashierLearnerId.isNotBlank() && cashierReceiptAmount.isNotBlank()) { Text("Save and issue receipt") }
                }
                Text("Recent receipts", color = DeepPlum, fontWeight = FontWeight.Bold)
                if (cashierReceiptRows.any { it.optString("status") !in setOf("Voided", "Void Requested") }) {
                    OutlinedTextField(value = cashierVoidReason, onValueChange = { cashierVoidReason = it.take(500) }, label = { Text("Reason for void request") }, modifier = Modifier.fillMaxWidth())
                }
                cashierReceiptRows.forEach { receipt ->
                    val learner = learners.firstOrNull { it.id == receipt.optString("learnerId") }
                    NativeInfoCard(
                        receipt.optString("receiptNo").ifBlank { receipt.optString("receiptNumber").ifBlank { "Receipt" } },
                        listOfNotNull(
                            learner?.fullName?.let { "Learner: " + it },
                            receipt.optString("date").takeIf { it.isNotBlank() }?.let { "Date: " + it },
                            receipt.optString("forText").takeIf { it.isNotBlank() }?.let { "Purpose: " + it },
                            receipt.optString("paymentMethod").takeIf { it.isNotBlank() }?.let { "Method: " + it },
                            "Amount: $" + "%.2f".format(receipt.optLong("totalCents", receipt.optLong("amount_minor")) / 100.0),
                            receipt.optString("status").takeIf { it.isNotBlank() }?.let { "Status: " + it },
                            if (receipt.optBoolean("pending_offline")) "Waiting to sync" else null
                        ).joinToString("\n")
                    )
                    Button(onClick = {
                        pendingReceiptPdf = receipt
                        val fileName = receipt.optString("receiptNo").ifBlank { receipt.optString("receiptNumber").ifBlank { "tinytoes-receipt" } }
                        receiptPdfLauncher.launch(fileName + ".pdf")
                    }, enabled = !loading) { Text("Download PDF receipt") }
                    if (receipt.optString("status") !in setOf("Voided", "Void Requested")) {
                        TextButton(onClick = {
                            scope.launch {
                                loading = true
                                val reason = cashierVoidReason.trim()
                                if (reason.length < 3) cashierVoidMessage = "Enter a clear reason (at least 3 characters)."
                                else {
                                    val requestId = "void-" + java.util.UUID.randomUUID().toString()
                                    val payload = org.json.JSONObject().put("receiptId", receipt.optString("_record_id")).put("reason", reason)
                                    runCatching {
                                        withContext(Dispatchers.IO) { TinyToesOfflineRepository(context).enqueue("receipt_void_request", requestId, branchId, data = payload) }
                                    }.onSuccess {
                                        cashierReceiptRows = cashierReceiptRows.map { row ->
                                            if (row.optString("_record_id") == receipt.optString("_record_id")) org.json.JSONObject(row.toString()).put("status", "Void Requested") else row
                                        }
                                        cashierVoidReason = ""
                                        cashierVoidMessage = "Void request queued. The server will apply the authorised void decision."
                                    }.onFailure { cashierVoidMessage = it.message ?: "Could not queue void request." }
                                }
                                loading = false
                            }
                        }) { Text("Request void for this receipt") }
                    }
                }
                if (cashierReceiptRows.isEmpty()) Text("No receipts are available for this branch yet.", color = Muted)
                if (receiptPdfMessage.isNotBlank()) Text(receiptPdfMessage, color = Plum)
                if (cashierVoidMessage.isNotBlank()) Text(cashierVoidMessage, color = Plum)
                Button(onClick = { scope.launch { loadSection("Cashier POS") } }, enabled = !loading) { Text("Refresh receipts") }
            } else if (section == "Fee Credits & Pay Later") {
                if (user.role == "cashier") {
                    Text("Record pay-later repayment", color = DeepPlum, fontWeight = FontWeight.Bold)
                    val payableAccounts = financeRows.filter { (type, row) ->
                        type == "credit_account" && row.optLong("outstandingCents") > 0L &&
                            (if (admin) row.optString("_branch_id") == selectedBranch else row.optString("_branch_id") == user.branchId)
                    }
                    Box {
                        OutlinedButton(onClick = { financeAccountPickerExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                            val chosen = payableAccounts.firstOrNull { it.second.optString("_record_id") == selectedFinanceAccountId }?.second
                            Text(chosen?.let { "Learner " + it.optString("learnerId") + " • $" + "%.2f".format(it.optLong("outstandingCents") / 100.0) } ?: "Choose pay-later account")
                        }
                        DropdownMenu(expanded = financeAccountPickerExpanded, onDismissRequest = { financeAccountPickerExpanded = false }) {
                            payableAccounts.forEach { (_, account) ->
                                DropdownMenuItem(
                                    text = { Text("Learner " + account.optString("learnerId") + " • $" + "%.2f".format(account.optLong("outstandingCents") / 100.0) + " outstanding") },
                                    onClick = { selectedFinanceAccountId = account.optString("_record_id"); financeAccountPickerExpanded = false }
                                )
                            }
                        }
                    }
                    OutlinedTextField(value = cashierRepaymentAmount, onValueChange = { cashierRepaymentAmount = it.filter { ch -> ch.isDigit() || ch == '.' }.take(12) }, label = { Text("Repayment received (USD)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                    Text("A numbered receipt is queued first. The account balance is reduced only after the matching receipt is accepted by the server.", color = Muted, style = MaterialTheme.typography.bodySmall)
                    Button(onClick = {
                        scope.launch {
                            loading = true
                            cashierRepaymentMessage = ""
                            try {
                                val account = payableAccounts.firstOrNull { it.second.optString("_record_id") == selectedFinanceAccountId }?.second
                                    ?: error("Choose an outstanding pay-later account.")
                                val branchId = account.optString("_branch_id").ifBlank { user.branchId.orEmpty() }
                                val accountId = account.optString("_record_id")
                                val outstanding = account.optLong("outstandingCents")
                                val repayment = java.math.BigDecimal(cashierRepaymentAmount).movePointRight(2).setScale(0, java.math.RoundingMode.HALF_UP).longValueExact()
                                require(repayment > 0L && repayment <= outstanding) { "Enter an amount greater than zero and no more than the outstanding balance." }
                                val receiptId = java.util.UUID.randomUUID().toString()
                                val receiptNo = "TT-" + java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE) + "-" + receiptId.take(8).uppercase()
                                val receipt = org.json.JSONObject()
                                    .put("receiptNo", receiptNo).put("totalCents", repayment)
                                    .put("learnerId", account.optString("learnerId"))
                                    .put("date", java.time.LocalDate.now().toString())
                                    .put("paymentMethod", "Cash").put("forText", "Pay-later repayment").put("status", "Paid")
                                val updatedAccount = org.json.JSONObject(account.toString())
                                    .put("outstandingCents", outstanding - repayment)
                                    .put("lastRepaymentReceiptId", receiptId)
                                    .put("lastRepaymentAmountCents", repayment)
                                    .put("lastRepaymentAt", java.time.Instant.now().toString())
                                val syncAccount = org.json.JSONObject(updatedAccount.toString())
                                syncAccount.remove("_record_id")
                                syncAccount.remove("_branch_id")
                                withContext(Dispatchers.IO) {
                                    val repository = TinyToesOfflineRepository(context)
                                    repository.enqueue("receipt", receiptId, branchId, data = receipt)
                                    repository.enqueue("credit_account", accountId, branchId, data = syncAccount)
                                }
                                financeRows = financeRows.map { (type, row) ->
                                    if (type == "credit_account" && row.optString("_record_id") == accountId) type to updatedAccount else type to row
                                }
                                selectedFinanceAccountId = ""
                                cashierRepaymentAmount = ""
                                cashierRepaymentMessage = "Receipt " + receiptNo + " and repayment update saved on this device. The receipt is queued before the balance update."
                            } catch (e: Exception) {
                                cashierRepaymentMessage = e.message ?: "Could not record repayment."
                            }
                            loading = false
                        }
                    }, enabled = !loading && selectedFinanceAccountId.isNotBlank() && cashierRepaymentAmount.isNotBlank()) { Text("Save repayment and issue receipt") }
                    if (cashierRepaymentMessage.isNotBlank()) Text(cashierRepaymentMessage, color = if (cashierRepaymentMessage.startsWith("Receipt ")) Color(0xFF047857) else Color(0xFFB45309))
                } else {
                Text("Learner fee credit", color = DeepPlum, fontWeight = FontWeight.Bold)
                Box {
                    OutlinedButton(onClick = { learnerPickerExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(learners.firstOrNull { it.id == financeLearnerId }?.fullName ?: "Choose learner")
                    }
                    DropdownMenu(expanded = learnerPickerExpanded, onDismissRequest = { learnerPickerExpanded = false }) {
                        learners.filter { it.status.equals("active", true) && (if (admin) it.branchId == selectedBranch else it.branchId == user.branchId) }.forEach { learner ->
                            DropdownMenuItem(text = { Text(learner.fullName) }, onClick = { financeLearnerId = learner.id; learnerPickerExpanded = false })
                        }
                    }
                }
                OutlinedTextField(value = financeAmount, onValueChange = { financeAmount = it.filter { ch -> ch.isDigit() || ch == '.' }.take(12) }, label = { Text("Credit amount (USD)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = financeYear, onValueChange = { financeYear = it.filter(Char::isDigit).take(4) }, label = { Text("Academic year") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = financeTerm, onValueChange = { financeTerm = it.filter(Char::isDigit).take(1) }, label = { Text("Academic term (1–3)") }, modifier = Modifier.fillMaxWidth())
                Button(onClick = {
                    scope.launch {
                        try {
                            val branchId = if (admin) selectedBranch else user.branchId.orEmpty()
                            require(branchId.isNotBlank() && financeLearnerId.isNotBlank()) { "Choose a branch and enter a learner ID." }
                            val cents = java.math.BigDecimal(financeAmount).movePointRight(2).setScale(0, java.math.RoundingMode.HALF_UP).longValueExact()
                            val year = financeYear.toInt()
                            val term = financeTerm.toInt()
                            require(cents > 0 && term in 1..3) { "Enter a positive amount and term 1, 2 or 3." }
                            val data = org.json.JSONObject().put("learnerId", financeLearnerId.trim()).put("amountCents", cents).put("remainingCents", cents).put("academicYear", year).put("academicTerm", term).put("createdAt", java.time.Instant.now().toString())
                            withContext(Dispatchers.IO) { TinyToesOfflineRepository(context).enqueue("fee_credit", java.util.UUID.randomUUID().toString(), branchId, data = data) }
                            financeMessage = "Fee credit saved on this device and queued for secure sync."
                        } catch (e: Exception) { error = e.message ?: "Could not save fee credit." }
                    }
                }, enabled = !loading && financeLearnerId.isNotBlank() && financeAmount.isNotBlank()) { Text("Save fee credit") }
                Divider(color = Border)
                Text("Pay-later account", color = DeepPlum, fontWeight = FontWeight.Bold)
                Box {
                    OutlinedButton(onClick = { learnerPickerExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(learners.firstOrNull { it.id == financeLearnerId }?.fullName ?: "Choose learner")
                    }
                    DropdownMenu(expanded = learnerPickerExpanded, onDismissRequest = { learnerPickerExpanded = false }) {
                        learners.filter { it.status.equals("active", true) && (if (admin) it.branchId == selectedBranch else it.branchId == user.branchId) }.forEach { learner ->
                            DropdownMenuItem(text = { Text(learner.fullName) }, onClick = { financeLearnerId = learner.id; learnerPickerExpanded = false })
                        }
                    }
                }
                OutlinedTextField(value = financeAmount, onValueChange = { financeAmount = it.filter { ch -> ch.isDigit() || ch == '.' }.take(12) }, label = { Text("Original amount (USD)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                Button(onClick = {
                    scope.launch {
                        try {
                            val branchId = if (admin) selectedBranch else user.branchId.orEmpty()
                            require(branchId.isNotBlank() && financeLearnerId.isNotBlank()) { "Choose a branch and enter a learner ID." }
                            val cents = java.math.BigDecimal(financeAmount).movePointRight(2).setScale(0, java.math.RoundingMode.HALF_UP).longValueExact()
                            require(cents > 0) { "Enter an amount greater than zero." }
                            val data = org.json.JSONObject().put("learnerId", financeLearnerId.trim()).put("originalAmountCents", cents).put("outstandingCents", cents).put("createdAt", java.time.Instant.now().toString())
                            withContext(Dispatchers.IO) { TinyToesOfflineRepository(context).enqueue("credit_account", java.util.UUID.randomUUID().toString(), branchId, data = data) }
                            financeMessage = "Pay-later account saved on this device and queued for secure sync."
                        } catch (e: Exception) { error = e.message ?: "Could not save pay-later account." }
                    }
                }, enabled = !loading && financeLearnerId.isNotBlank() && financeAmount.isNotBlank()) { Text("Create pay-later account") }
                if (financeMessage.isNotBlank()) Text(financeMessage, color = Color(0xFF047857))
                }
                Text("Existing balances", color = DeepPlum, fontWeight = FontWeight.Bold)
                financeRows.forEach { (type, row) ->
                    val cents = if (type == "fee_credit") row.optLong("remainingCents", row.optLong("amountCents")) else row.optLong("outstandingCents", row.optLong("originalAmountCents"))
                    NativeInfoCard(if (type == "fee_credit") "Fee credit • " + row.optString("learnerId") else "Pay later • " + row.optString("learnerId"), "$" + "%.2f".format(cents / 100.0))
                }
                if (financeRows.isEmpty()) Text("No synced fee credits or pay-later accounts.", color = Muted)
            } else if (section == "My Fees & Slips") {
                val child = learners.firstOrNull()
                val receipts = financeRows.filter { it.first == "receipt" && it.second.optString("status") != "Voided" }
                val credits = financeRows.filter { it.first == "fee_credit" }
                val accounts = financeRows.filter { it.first == "credit_account" }
                val paidCents = receipts.sumOf { it.second.optLong("totalCents", it.second.optLong("amount_minor")) }
                val creditRemaining = credits.sumOf { it.second.optLong("remainingCents") }
                val payLaterRemaining = accounts.sumOf { it.second.optLong("outstandingCents") }
                Text("Fees and payment slips for your linked child", color = DeepPlum, fontWeight = FontWeight.Bold)
                if (child == null) NativeInfoCard("No linked learner", "Please contact the school office to link your parent account.")
                else {
                    NativeInfoCard("Payments recorded", "$" + "%.2f".format(paidCents / 100.0) + "\n${receipts.size} receipt(s)")
                    NativeInfoCard("Fee credit remaining", "$" + "%.2f".format(creditRemaining / 100.0))
                    NativeInfoCard("Pay-later outstanding", "$" + "%.2f".format(payLaterRemaining / 100.0))
                    Text("Payment slips", color = DeepPlum, fontWeight = FontWeight.Bold)
                    if (receipts.isEmpty()) Text("No payment slips are available yet.", color = Muted)
                    receipts.forEach { (_, receipt) ->
                        NativeInfoCard(
                            receipt.optString("receiptNumber").ifBlank { receipt.optString("receiptNo").ifBlank { "Payment receipt" } },
                            listOfNotNull(
                                receipt.optString("date").takeIf { it.isNotBlank() }?.let { "Date: $it" },
                                receipt.optString("description").takeIf { it.isNotBlank() }?.let { "Description: $it" },
                                receipt.optString("paymentMethod").takeIf { it.isNotBlank() }?.let { "Method: $it" },
                                receipt.optString("status").takeIf { it.isNotBlank() }?.let { "Status: $it" },
                                ("Amount: $" + "%.2f".format(receipt.optLong("totalCents", receipt.optLong("amount_minor")) / 100.0))
                            ).joinToString("\n")
                        )
                        Button(onClick = {
                            pendingReceiptPdf = receipt
                            val fileName = receipt.optString("receiptNumber").ifBlank { receipt.optString("receiptNo").ifBlank { "tinytoes-receipt" } }
                            receiptPdfLauncher.launch(fileName + ".pdf")
                        }, enabled = !loading) { Text("Download PDF slip") }
                    }
                    if (receiptPdfMessage.isNotBlank()) Text(receiptPdfMessage, color = Plum)
                    Text("Credits and pay-later", color = DeepPlum, fontWeight = FontWeight.Bold)
                    if (credits.isEmpty() && accounts.isEmpty()) Text("No fee credits or pay-later accounts are recorded.", color = Muted)
                    credits.forEach { (_, item) -> NativeInfoCard("Fee credit", "Remaining: $" + "%.2f".format(item.optLong("remainingCents") / 100.0)) }
                    accounts.forEach { (_, item) -> NativeInfoCard("Pay-later account", "Outstanding: $" + "%.2f".format(item.optLong("outstandingCents") / 100.0)) }
                    Text("Amounts reflect records synced by the school. Contact the school office for an official statement or any correction.", color = Muted, style = MaterialTheme.typography.bodySmall)
                }
                Button(onClick = { scope.launch { loadSection("My Fees & Slips") } }, enabled = !loading) { Text("Refresh fees and slips") }
            } else if (section == "My Credits & Pay Later") {
                val child = learners.firstOrNull()
                val credits = financeRows.filter { it.first == "fee_credit" }
                val accounts = financeRows.filter { it.first == "credit_account" }
                val creditRemaining = credits.sumOf { it.second.optLong("remainingCents") }
                val payLaterRemaining = accounts.sumOf { it.second.optLong("outstandingCents") }
                Text("Credits and pay-later for your linked child", color = DeepPlum, fontWeight = FontWeight.Bold)
                if (child == null) NativeInfoCard("No linked learner", "Please contact the school office to link your parent account.")
                else {
                    NativeInfoCard("Fee credit remaining", "$" + "%.2f".format(creditRemaining / 100.0) + "\\n" + credits.size + " credit record(s)")
                    NativeInfoCard("Pay-later outstanding", "$" + "%.2f".format(payLaterRemaining / 100.0) + "\\n" + accounts.size + " account(s)")
                    Text("Fee credits", color = DeepPlum, fontWeight = FontWeight.Bold)
                    if (credits.isEmpty()) Text("No fee credits are recorded.", color = Muted)
                    credits.forEach { (_, item) ->
                        NativeInfoCard(item.optString("description").ifBlank { "Fee credit" }, listOfNotNull(
                            item.optString("date").takeIf { it.isNotBlank() }?.let { "Date: $it" },
                            item.optString("status").takeIf { it.isNotBlank() }?.let { "Status: $it" },
                            ("Remaining: $" + "%.2f".format(item.optLong("remainingCents") / 100.0))
                        ).joinToString("\\n"))
                    }
                    Text("Pay-later accounts", color = DeepPlum, fontWeight = FontWeight.Bold)
                    if (accounts.isEmpty()) Text("No pay-later accounts are recorded.", color = Muted)
                    accounts.forEach { (_, item) ->
                        NativeInfoCard(item.optString("description").ifBlank { "Pay-later account" }, listOfNotNull(
                            item.optString("date").takeIf { it.isNotBlank() }?.let { "Date: $it" },
                            item.optString("status").takeIf { it.isNotBlank() }?.let { "Status: $it" },
                            ("Outstanding: $" + "%.2f".format(item.optLong("outstandingCents") / 100.0))
                        ).joinToString("\\n"))
                    }
                    Text("Balances reflect school records synced to this device. Contact the school office for an official statement or correction.", color = Muted, style = MaterialTheme.typography.bodySmall)
                }
                Button(onClick = { scope.launch { loadSection("My Credits & Pay Later") } }, enabled = !loading) { Text("Refresh credits and pay-later") }
            } else if (section == "My Attendance") {
                val child = learners.firstOrNull()
                Text("Attendance history for your linked child", color = DeepPlum, fontWeight = FontWeight.Bold)
                if (child == null) NativeInfoCard("No linked learner", "Please contact the school office to link your parent account.")
                else if (attendanceRows.isEmpty()) NativeInfoCard("No attendance records available", "Attendance records for ${child.fullName} will appear here when published by the school.")
                else attendanceRows.forEach { row ->
                    NativeInfoCard(
                        "${row.date.ifBlank { "Undated" }} · ${row.status.ifBlank { "Not specified" }}",
                        listOfNotNull(row.notes.takeIf { it.isNotBlank() }?.let { "Note: $it" }).joinToString("\n").ifBlank { "Attendance record for ${child.fullName}" }
                    )
                }
                Button(onClick = { scope.launch { loadSection("My Attendance") } }, enabled = !loading) { Text("Refresh attendance") }
            } else if (section == "My Transport") {
                val child = learners.firstOrNull()
                Text("Transport information for your linked child", color = DeepPlum, fontWeight = FontWeight.Bold)
                Text("Only transport entries explicitly linked to your child are shown.", color = Muted, style = MaterialTheme.typography.bodySmall)
                if (child == null) {
                    NativeInfoCard("No linked learner", "Please contact the school office to link your parent account to your child.")
                } else if (transportRows.isEmpty()) {
                    NativeInfoCard("No transport assignment available", "The school has not published a transport entry linked to ${child.fullName}. Contact the school office if you need assistance.")
                } else {
                    transportRows.forEach { row ->
                        NativeInfoCard(
                            row.optString("routeName").ifBlank { row.optString("name", "Transport service") },
                            listOfNotNull(
                                row.optString("date").takeIf { it.isNotBlank() }?.let { "Service date: $it" },
                                row.optString("vehicle").takeIf { it.isNotBlank() }?.let { "Vehicle: $it" },
                                row.optString("driver").takeIf { it.isNotBlank() }?.let { "Driver: $it" },
                                row.optString("pickupTime").takeIf { it.isNotBlank() }?.let { "Pickup: $it" },
                                row.optString("dropoffTime").takeIf { it.isNotBlank() }?.let { "Drop-off: $it" },
                                row.optString("details").takeIf { it.isNotBlank() }
                            ).joinToString("\n")
                        )
                    }
                }
                Button(onClick = { scope.launch { loadSection("My Transport") } }, enabled = !loading) { Text("Refresh transport information") }
            } else if (section == "School Info") {
                val child = learners.firstOrNull()
                val schoolBranch = branches.firstOrNull { it.id == child?.branchId }
                Text("School contact information", color = DeepPlum, fontWeight = FontWeight.Bold)
                Text("Contact details for the branch linked to your child.", color = Muted, style = MaterialTheme.typography.bodySmall)
                if (child == null) NativeInfoCard("No linked learner", "Please contact the school office to link your parent account.")
                else if (schoolBranch == null) NativeInfoCard("School details unavailable", "Please contact the school office for branch contact information.")
                else {
                    NativeInfoCard(schoolBranch.name, listOfNotNull(
                        schoolBranch.address.takeIf { it.isNotBlank() },
                        schoolBranch.phone.takeIf { it.isNotBlank() }?.let { "Phone: $it" },
                        schoolBranch.email.takeIf { it.isNotBlank() }?.let { "Email: $it" }
                    ).joinToString("\n").ifBlank { "Please contact the school office for more information." })
                }
                Button(onClick = { scope.launch { loadSection("School Info") } }, enabled = !loading) { Text("Refresh school information") }
            } else if (section == "My Child") {
                val child = learners.firstOrNull()
                Text("Your child’s school profile", color = DeepPlum, fontWeight = FontWeight.Bold)
                Text("This profile is loaded from the learner record linked to your parent account.", color = Muted, style = MaterialTheme.typography.bodySmall)
                if (child == null) {
                    NativeInfoCard("No linked learner", "Please contact the school office to link your parent account to your child’s learner record.")
                } else {
                    NativeInfoCard(child.fullName, listOfNotNull(
                        child.className?.takeIf { it.isNotBlank() }?.let { "Class: $it" },
                        child.dateOfBirth?.takeIf { it.isNotBlank() }?.let { "Date of birth: $it" },
                        child.enrollmentDate?.takeIf { it.isNotBlank() }?.let { "Enrollment date: $it" },
                        child.guardianName?.takeIf { it.isNotBlank() }?.let { "Parent / guardian: $it" },
                        child.guardianPhone?.takeIf { it.isNotBlank() }?.let { "Contact: $it" },
                        "Enrollment status: ${child.status}"
                    ).joinToString("\n"))
                }
                Button(onClick = { scope.launch { loadSection("My Child") } }, enabled = !loading) { Text("Refresh child profile") }
            } else if (section == "My Class") {
                val rosterBranch = if (admin) selectedBranch else user.branchId
                val roster = learners.filter { learner ->
                    learner.status.equals("active", true) &&
                        (rosterBranch.isNullOrBlank() || learner.branchId == rosterBranch)
                }.sortedWith(compareBy<NativeLearner> { it.className.orEmpty() }.thenBy { it.fullName })
                Text("Class Roster", color = DeepPlum, fontWeight = FontWeight.Bold)
                Text("Active learners in the ${if (admin) "selected" else "assigned"} branch. Learner records are loaded from the existing school system.", color = Muted, style = MaterialTheme.typography.bodySmall)
                Text("${roster.size} active learner(s)", color = DeepPlum, fontWeight = FontWeight.SemiBold)
                roster.groupBy { it.className?.takeIf { name -> name.isNotBlank() } ?: "Class not assigned" }
                    .toSortedMap()
                    .forEach { (className, classLearners) ->
                        Text(className + " • " + classLearners.size, color = Plum, fontWeight = FontWeight.Bold)
                        classLearners.forEach { learner ->
                            NativeInfoCard(
                                learner.fullName,
                                listOfNotNull(
                                    learner.dateOfBirth?.takeIf { it.isNotBlank() }?.let { "Date of birth: $it" },
                                    learner.guardianName?.takeIf { it.isNotBlank() }?.let { "Guardian: $it" },
                                    "Status: ${learner.status}"
                                ).joinToString("\n")
                            )
                        }
                    }
                if (roster.isEmpty()) Text("No active learners were found for this branch.", color = Muted)
                Button(onClick = { scope.launch { loadSection("My Class") } }, enabled = !loading) { Text("Refresh class roster") }
            } else if (section == "Learners") {
                if (user.role in setOf("owner", "administrator", "branch_manager", "receptionist")) {
                    Text("Register a learner", color = DeepPlum, fontWeight = FontWeight.Bold)
                    OutlinedTextField(value = learnerNameInput, onValueChange = { learnerNameInput = it }, label = { Text("Learner full name") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = learnerClassInput, onValueChange = { learnerClassInput = it }, label = { Text("Class") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = guardianNameInput, onValueChange = { guardianNameInput = it }, label = { Text("Guardian name") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = guardianPhoneInput, onValueChange = { guardianPhoneInput = it }, label = { Text("Guardian phone") }, modifier = Modifier.fillMaxWidth())
                    Button(onClick = {
                        scope.launch {
                            loading = true
                            error = ""
                            learnerSaveMessage = ""
                            try {
                                val branchId = if (admin) selectedBranch else user.branchId.orEmpty()
                                require(branchId.isNotBlank()) { "Select a branch before registering a learner." }
                                val payload = org.json.JSONObject()
                                    .put("full_name", learnerNameInput.trim())
                                    .put("class_name", learnerClassInput.trim())
                                    .put("guardian_name", guardianNameInput.trim())
                                    .put("guardian_phone", guardianPhoneInput.trim())
                                    .put("branch_id", branchId)
                                withContext(Dispatchers.IO) { api.createLearner(payload) }
                                learnerNameInput = ""
                                learnerClassInput = ""
                                guardianNameInput = ""
                                guardianPhoneInput = ""
                                learners = withContext(Dispatchers.IO) { loadLearnersWithCache() }
                                learnerSaveMessage = "Learner registered successfully."
                            } catch (e: Exception) {
                                error = e.message ?: "Learner registration failed."
                            }
                            loading = false
                        }
                    }, enabled = learnerNameInput.isNotBlank() && !loading) { Text("Save learner") }
                    if (learnerSaveMessage.isNotBlank()) Text(learnerSaveMessage, color = Color(0xFF047857))
                }
                Text("${learners.size} learner records", color = Muted)
                learners.filter { selectedBranch.isBlank() || it.branchId == selectedBranch || !admin }.forEach { learner ->
                    NativeInfoCard(learner.fullName, "Class: ${learner.className ?: "Not set"}\nStatus: ${learner.status}\nLearner ID: ${learner.id}")
                }
                if (learners.isEmpty() && !loading) Text("No learner records were returned.", color = Muted)
            } else if (section == "Staff Accounts") {
                val staffRoleOptions = if (user.role == "owner") listOf("administrator", "branch_manager", "accountant", "cashier", "teacher", "receptionist")
                    else listOf("branch_manager", "accountant", "cashier", "teacher", "receptionist")
                val staffInScope = staff.filter { member ->
                    member.role != "parent" && (selectedBranch.isBlank() || selectedBranch == "all" || member.branchId == selectedBranch)
                }
                Text("Create staff account", color = DeepPlum, fontWeight = FontWeight.Bold)
                OutlinedTextField(value = staffFullName, onValueChange = { staffFullName = it.take(120) }, label = { Text("Full name") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = staffUsername, onValueChange = { staffUsername = it.take(60) }, label = { Text("Username") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = staffEmail, onValueChange = { staffEmail = it.take(120) }, label = { Text("Email (optional)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = staffPassword, onValueChange = { staffPassword = it.take(120) }, label = { Text("Temporary password (minimum 8 characters)") }, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                Text("Account role", color = DeepPlum, fontWeight = FontWeight.SemiBold)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    staffRoleOptions.forEach { role ->
                        FilterChip(selected = staffRole == role, onClick = { staffRole = role }, label = { Text(role.replace('_', ' ').replaceFirstChar { it.uppercase() }) })
                    }
                }
                Text("Assigned branch: " + (if (staffRole == "administrator" && user.role == "owner") "All branches" else branches.firstOrNull { it.id == selectedBranch }?.name ?: "Select a branch above"), color = Muted, style = MaterialTheme.typography.bodySmall)
                if (staffAccountMessage.isNotBlank()) Text(staffAccountMessage, color = Plum)
                Button(onClick = {
                    scope.launch {
                        loading = true
                        staffAccountMessage = ""
                        try {
                            require(staffFullName.isNotBlank() && staffUsername.isNotBlank()) { "Enter the staff member's name and username." }
                            require(staffPassword.length >= 8) { "Temporary password must be at least 8 characters." }
                            val branchId = if (staffRole == "administrator" && user.role == "owner") null else selectedBranch.takeIf { it.isNotBlank() && it != "all" }
                            require(branchId != null || (staffRole == "administrator" && user.role == "owner")) { "Select one active branch for this staff account." }
                            val payload = org.json.JSONObject()
                                .put("full_name", staffFullName.trim())
                                .put("username", staffUsername.trim())
                                .put("password", staffPassword)
                                .put("email", if (staffEmail.isBlank()) org.json.JSONObject.NULL else staffEmail.trim())
                                .put("role", staffRole)
                                .put("branch_id", branchId ?: org.json.JSONObject.NULL)
                            withContext(Dispatchers.IO) { api.createUser(payload) }
                            staffFullName = ""
                            staffUsername = ""
                            staffPassword = ""
                            staffEmail = ""
                            staffAccountMessage = "Staff account created successfully."
                            staff = withContext(Dispatchers.IO) { api.staffUsers() }
                        } catch (e: Exception) {
                            staffAccountMessage = e.message ?: "Could not create staff account."
                        }
                        loading = false
                    }
                }, enabled = !loading && staffFullName.isNotBlank() && staffUsername.isNotBlank() && staffPassword.length >= 8) { Text("Create staff account") }
                Divider(color = Border)
                Text("${staffInScope.size} staff account(s)", color = DeepPlum, fontWeight = FontWeight.SemiBold)
                staffInScope.forEach { member ->
                    NativeInfoCard(member.fullName, "@${member.username} • ${member.role.replace('_', ' ')}\n${branches.firstOrNull { it.id == member.branchId }?.name ?: "All branches"} • ${if (member.active) "Active" else "Inactive"}")
                    if (member.id != user.id && (member.role != "owner" || user.role == "owner")) {
                        TextButton(onClick = {
                            scope.launch {
                                loading = true
                                runCatching { withContext(Dispatchers.IO) { api.updateUser(member.id, org.json.JSONObject().put("active", !member.active)) } }
                                    .onSuccess {
                                        staffAccountMessage = if (member.active) "Staff account deactivated." else "Staff account reactivated."
                                        staff = withContext(Dispatchers.IO) { api.staffUsers() }
                                    }
                                    .onFailure { staffAccountMessage = it.message ?: "Could not update staff account." }
                                loading = false
                            }
                        }, enabled = !loading) { Text(if (member.active) "Deactivate account" else "Reactivate account") }
                    }
                }
                Button(onClick = { scope.launch { loadSection("Staff Accounts") } }, enabled = !loading) { Text("Refresh staff accounts") }
            } else if (section == "Parent Portal Accounts") {
                Text("Create parent portal account", color = DeepPlum, fontWeight = FontWeight.Bold)
                Text("Each parent login must be linked to one active learner in the selected branch.", color = Muted, style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(value = parentFullName, onValueChange = { parentFullName = it }, label = { Text("Parent full name") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = parentUsername, onValueChange = { parentUsername = it }, label = { Text("Username") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = parentEmail, onValueChange = { parentEmail = it }, label = { Text("Email (optional)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = parentPassword, onValueChange = { parentPassword = it }, label = { Text("Temporary password (minimum 8 characters)") }, visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                if (branches.isNotEmpty()) Text("Branch: ${branches.firstOrNull { it.id == selectedBranch }?.name ?: "Select a branch"}", color = Muted)
                Box {
                    OutlinedButton(onClick = { parentLearnerPickerExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(learners.firstOrNull { it.id == parentLearnerId }?.fullName ?: "Link active learner")
                    }
                    DropdownMenu(expanded = parentLearnerPickerExpanded, onDismissRequest = { parentLearnerPickerExpanded = false }) {
                        learners.filter { it.status.equals("active", true) && it.branchId == selectedBranch }.forEach { learner ->
                            DropdownMenuItem(text = { Text(learner.fullName) }, onClick = { parentLearnerId = learner.id; parentLearnerPickerExpanded = false })
                        }
                    }
                }
                Button(onClick = {
                    scope.launch {
                        loading = true
                        parentAccountMessage = ""
                        try {
                            require(selectedBranch.isNotBlank()) { "Select an active branch first." }
                            require(parentFullName.isNotBlank() && parentUsername.isNotBlank()) { "Enter the parent's name and username." }
                            require(parentPassword.length >= 8) { "Temporary password must be at least 8 characters." }
                            require(parentLearnerId.isNotBlank()) { "Link this account to an active learner." }
                            val payload = org.json.JSONObject()
                                .put("full_name", parentFullName.trim())
                                .put("username", parentUsername.trim())
                                .put("password", parentPassword)
                                .put("email", if (parentEmail.isBlank()) org.json.JSONObject.NULL else parentEmail.trim())
                                .put("role", "parent")
                                .put("branch_id", selectedBranch)
                                .put("learner_id", parentLearnerId)
                            withContext(Dispatchers.IO) { api.createUser(payload) }
                            parentFullName = ""
                            parentUsername = ""
                            parentPassword = ""
                            parentEmail = ""
                            parentLearnerId = ""
                            staff = withContext(Dispatchers.IO) { api.staffUsers() }
                            parentAccountMessage = "Parent portal account created and linked to the selected learner."
                        } catch (e: Exception) {
                            parentAccountMessage = e.message ?: "Could not create parent account."
                        }
                        loading = false
                    }
                }, enabled = !loading && parentFullName.isNotBlank() && parentUsername.isNotBlank() && parentPassword.length >= 8 && parentLearnerId.isNotBlank()) { Text("Create parent account") }
                if (parentAccountMessage.isNotBlank()) Text(parentAccountMessage, color = if (parentAccountMessage.startsWith("Parent portal")) Color(0xFF047857) else Color(0xFFB45309))
                Divider(color = Border)
                Text("Parent Portal Accounts (${staff.count { it.role == "parent" }})", color = DeepPlum, fontWeight = FontWeight.Bold)
                staff.filter { it.role == "parent" }.forEach { member ->
                    NativeInfoCard(member.fullName, "@${member.username} • ${branches.firstOrNull { it.id == member.branchId }?.name ?: "Branch unavailable"}\n${if (member.active) "Active" else "Inactive"}")
                    TextButton(onClick = {
                        scope.launch {
                            loading = true
                            runCatching { withContext(Dispatchers.IO) { api.updateUser(member.id, org.json.JSONObject().put("active", !member.active)) } }
                                .onSuccess {
                                    parentAccountMessage = if (member.active) "Parent portal account deactivated." else "Parent portal account reactivated."
                                    staff = withContext(Dispatchers.IO) { api.staffUsers() }
                                }
                                .onFailure { parentAccountMessage = it.message ?: "Could not update parent account." }
                            loading = false
                        }
                    }, enabled = !loading) { Text(if (member.active) "Deactivate account" else "Reactivate account") }
                }
                if (staff.none { it.role == "parent" }) Text("No parent portal accounts have been created yet.", color = Muted)
            } else if (section == "School Notices") {
                val canPostNotice = user.role in setOf("owner", "administrator", "branch_manager", "teacher")
                Text(if (canPostNotice) "School Notices & Announcements" else "Notices from the School", color = DeepPlum, fontWeight = FontWeight.Bold)
                Text("Announcements are scoped to a branch and may target all classes or a specific class. Parents only receive notices allowed for their linked learner.", color = Muted, style = MaterialTheme.typography.bodySmall)
                if (canPostNotice) {
                    OutlinedTextField(value = noticeDateInput, onValueChange = { noticeDateInput = it }, label = { Text("Notice date (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Text("Target group", color = DeepPlum, fontWeight = FontWeight.SemiBold)
                    listOf("All Classes", "Daycare", "Playgroup", "Pre-School", "Reception").forEach { group ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = noticeGroupInput == group, onClick = { noticeGroupInput = group })
                            Text(group, color = Ink)
                        }
                    }
                    OutlinedTextField(value = noticeTitleInput, onValueChange = { noticeTitleInput = it }, label = { Text("Notice title") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(value = noticeBodyInput, onValueChange = { if (it.length <= 3000) noticeBodyInput = it }, label = { Text("Announcement message") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
                    if (noticeStatus.isNotBlank()) Text(noticeStatus, color = Plum)
                    Button(onClick = {
                        val validDate = runCatching { java.time.LocalDate.parse(noticeDateInput); true }.getOrDefault(false)
                        val branchId = if (admin) selectedBranch else user.branchId.orEmpty()
                        if (!validDate || branchId.isBlank() || noticeTitleInput.isBlank() || noticeBodyInput.isBlank()) {
                            noticeStatus = "Enter a valid date, branch, title and announcement."
                        } else scope.launch {
                            val id = "not-" + java.util.UUID.randomUUID().toString()
                            val data = org.json.JSONObject().put("id", id).put("branchId", branchId)
                                .put("date", noticeDateInput).put("targetGroup", noticeGroupInput)
                                .put("title", noticeTitleInput.trim()).put("body", noticeBodyInput.trim())
                                .put("author", user.name + " (" + user.role + ")")
                            runCatching { withContext(Dispatchers.IO) { TinyToesOfflineRepository(context).enqueue("notice", id, branchId, data = data) } }
                                .onSuccess {
                                    noticeRows = listOf(org.json.JSONObject(data.toString())) + noticeRows
                                    noticeTitleInput = ""; noticeBodyInput = ""
                                    noticeStatus = "Announcement saved and queued for synchronisation."
                                }.onFailure { noticeStatus = it.message ?: "Notice could not be saved." }
                        }
                    }, enabled = noticeTitleInput.isNotBlank() && noticeBodyInput.isNotBlank()) { Text("Publish announcement") }
                }
                Text(if (canPostNotice) "Published notices" else "School announcements", color = DeepPlum, fontWeight = FontWeight.Bold)
                noticeRows.forEach { row ->
                    NativeInfoCard(row.optString("title", "School notice"), row.optString("date") + " • " + row.optString("targetGroup", "All Classes") + "\n" + row.optString("body") + "\n" + row.optString("author"))
                }
                if (noticeRows.isEmpty()) Text("No notices are available.", color = Muted)
                Button(onClick = { scope.launch { loadSection("School Notices") } }, enabled = !loading) { Text("Refresh notices") }
            } else if (section == "Care & Meals") {
                val careBranch = if (admin) selectedBranch else user.branchId
                val careLearners = learners.filter { it.branchId == careBranch || (admin && careBranch.isBlank()) }
                Text("Daily Care Log", color = DeepPlum, fontWeight = FontWeight.Bold)
                Text("Record meals, rest and daily wellbeing notes for each learner. Entries remain queued offline until they synchronise.", color = Muted, style = MaterialTheme.typography.bodySmall)
                if (careLearners.isEmpty()) Text("No learners are available for this branch.", color = Muted)
                else {
                    careLearners.forEach { learner ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = careLearnerId == learner.id, onClick = { careLearnerId = learner.id })
                            Text(learner.fullName + " • " + (learner.className ?: ""), color = Ink)
                        }
                    }
                    OutlinedTextField(value = careDateInput, onValueChange = { careDateInput = it }, label = { Text("Care date (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = careMealInput, onValueChange = { careMealInput = it }, label = { Text("Meal") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = careNapInput, onValueChange = { careNapInput = it }, label = { Text("Nap / rest") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = careNoteInput, onValueChange = { careNoteInput = it }, label = { Text("Daily activity or care note") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
                    if (careLogStatus.isNotBlank()) Text(careLogStatus, color = Plum)
                    Button(onClick = {
                        val validDate = runCatching { java.time.LocalDate.parse(careDateInput); true }.getOrDefault(false)
                        val learner = careLearners.firstOrNull { it.id == careLearnerId }
                        if (!validDate || learner == null || careMealInput.isBlank() || careNapInput.isBlank() || careNoteInput.isBlank()) {
                            careLogStatus = "Enter a valid date and complete all care details."
                        } else scope.launch {
                            val id = "care-" + java.util.UUID.randomUUID().toString()
                            val branchId = learner.branchId ?: user.branchId.orEmpty()
                            val data = org.json.JSONObject().put("id", id).put("branchId", branchId)
                                .put("date", careDateInput).put("learnerId", learner.id)
                                .put("meals", careMealInput.trim()).put("nap", careNapInput.trim())
                                .put("mood", "Not specified").put("note", careNoteInput.trim()).put("loggedBy", user.name)
                            runCatching { withContext(Dispatchers.IO) { TinyToesOfflineRepository(context).enqueue("care_log", id, branchId, data = data) } }
                                .onSuccess {
                                    careLogRows = listOf(org.json.JSONObject(data.toString())) + careLogRows
                                    careMealInput = ""; careNapInput = ""; careNoteInput = ""
                                    careLogStatus = "Care log saved and queued for synchronisation."
                                }.onFailure { careLogStatus = it.message ?: "Care log could not be saved." }
                        }
                    }, enabled = careLearnerId.isNotBlank()) { Text("Save care log") }
                }
                Text("Care Logs", color = DeepPlum, fontWeight = FontWeight.Bold)
                val careNames = careLearners.associateBy { it.id }
                careLogRows.forEach { row ->
                    val learnerName = careNames[row.optString("learnerId")]?.fullName ?: "Learner"
                    NativeInfoCard(learnerName, row.optString("date") + "\nMeal: " + row.optString("meals") + "\nNap: " + row.optString("nap") + "\nNote: " + row.optString("note"))
                }
                if (careLogRows.isEmpty()) Text("No care logs have been recorded for this branch.", color = Muted)
                Button(onClick = { scope.launch { loadSection("Care & Meals") } }, enabled = !loading) { Text("Refresh care logs") }
            } else if (section == "Parent Messages") {
                val availableLearners = if (user.role == "parent") learners.take(1) else learners.filter { if (admin) selectedBranch.isBlank() || selectedBranch == "all" || it.branchId == selectedBranch else it.branchId == user.branchId }
                val isParent = user.role == "parent"
                val canSendMessage = user.role in setOf("owner", "administrator", "teacher", "parent")
                Text(if (isParent) "Message the School" else "Parent–Teacher Messaging", color = DeepPlum, fontWeight = FontWeight.Bold)
                Text("Private conversations are linked to a learner and visible only to that learner's parent account and authorised school staff.", color = Muted, style = MaterialTheme.typography.bodySmall)
                if (!isParent && availableLearners.isNotEmpty()) {
                    Text("Learner", color = DeepPlum, fontWeight = FontWeight.SemiBold)
                    availableLearners.forEach { learner ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = messageLearnerId == learner.id, onClick = { messageLearnerId = learner.id })
                            Text(learner.fullName + " • " + (learner.className ?: ""), color = Ink)
                        }
                    }
                } else if (isParent) {
                    Text("Linked learner: " + (availableLearners.firstOrNull()?.fullName ?: "No linked learner account was returned"), color = Ink)
                }
                if (canSendMessage) {
                    OutlinedTextField(value = messageBodyInput, onValueChange = { if (it.length <= 1500) messageBodyInput = it }, label = { Text("Write your message") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
                    if (parentMessageStatus.isNotBlank()) Text(parentMessageStatus, color = Plum)
                    Button(onClick = {
                        val learner = availableLearners.firstOrNull { it.id == messageLearnerId }
                        val body = messageBodyInput.trim()
                        if (learner == null || body.isBlank()) parentMessageStatus = "Select a linked learner and enter a message."
                        else scope.launch {
                            val id = "msg-" + java.util.UUID.randomUUID().toString()
                            val data = org.json.JSONObject().put("id", id).put("branchId", learner.branchId ?: user.branchId.orEmpty())
                                .put("learnerId", learner.id).put("body", body).put("senderName", user.name)
                                .put("senderRole", if (isParent) "parent" else if (admin) "administrator" else "teacher")
                                .put("sentAt", java.time.Instant.now().toString())
                            runCatching { withContext(Dispatchers.IO) { TinyToesOfflineRepository(context).enqueue("parent_message", id, learner.branchId ?: user.branchId.orEmpty(), data = data) } }
                                .onSuccess {
                                    parentMessageRows = parentMessageRows + org.json.JSONObject(data.toString())
                                    messageBodyInput = ""
                                    parentMessageStatus = "Message saved and queued for secure sync."
                                }.onFailure { parentMessageStatus = it.message ?: "Message could not be saved." }
                        }
                    }, enabled = availableLearners.isNotEmpty() && messageBodyInput.isNotBlank()) { Text("Send message") }
                } else {
                    Text("This role can review parent messages but cannot send replies. Use the assigned teacher or school administrator account to respond.", color = Muted, style = MaterialTheme.typography.bodySmall)
                }
                Text("Conversation", color = DeepPlum, fontWeight = FontWeight.Bold)
                val visibleMessages = parentMessageRows.filter { it.optString("learnerId") in availableLearners.map { learner -> learner.id }.toSet() }
                visibleMessages.forEach { row ->
                    val from = row.optString("senderName").ifBlank { if (row.optString("senderRole") == "parent") "Parent" else "School" }
                    NativeInfoCard(from, row.optString("sentAt") + "\n" + row.optString("body"))
                }
                if (visibleMessages.isEmpty()) Text("No messages yet.", color = Muted)
                Button(onClick = { scope.launch { loadSection("Parent Messages") } }, enabled = !loading) { Text("Refresh conversation") }
            } else if (section == "Lesson Schedule") {
                Text("Published lesson plans for the ${if (admin) "selected" else "assigned"} branch. This is a read-only view of existing lesson records.", color = Muted, style = MaterialTheme.typography.bodySmall)
                Button(onClick = { scope.launch { loadSection("Lesson Schedule") } }, enabled = !loading) { Text("Refresh lesson schedule") }
                if (lessonRows.isEmpty()) {
                    NativeInfoCard("No lesson plans yet", "Lesson plans created by authorised teachers and administrators will appear here after they synchronise.")
                } else {
                    lessonRows.sortedWith(compareBy<org.json.JSONObject> { it.optString("date") }.thenBy { it.optString("className") }).forEach { plan ->
                        NativeInfoCard(
                            plan.optString("date") + " • " + plan.optString("className", "Class not assigned"),
                            listOf(
                                plan.optString("title"),
                                "Learning objectives: " + plan.optString("objectives"),
                                plan.optString("materials").takeIf { it.isNotBlank() }?.let { "Materials / activities: " + it }.orEmpty(),
                                plan.optString("teacherName").takeIf { it.isNotBlank() }?.let { "Teacher: " + it }.orEmpty()
                            ).filter { it.isNotBlank() }.joinToString("\n")
                        )
                    }
                }
            } else if (section == "Lesson Planner") {
                Text("Create and review class lesson plans. Plans are saved locally and synchronised when connectivity returns.", color = Muted, style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(value = lessonDateInput, onValueChange = { lessonDateInput = it }, label = { Text("Lesson date (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = lessonClassInput, onValueChange = { lessonClassInput = it }, label = { Text("Class / group") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = lessonTitleInput, onValueChange = { lessonTitleInput = it }, label = { Text("Lesson / activity title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = lessonObjectivesInput, onValueChange = { lessonObjectivesInput = it }, label = { Text("Learning objectives") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
                OutlinedTextField(value = lessonMaterialsInput, onValueChange = { lessonMaterialsInput = it }, label = { Text("Materials and activities") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
                if (lessonMessage.isNotBlank()) Text(lessonMessage, color = Plum)
                Button(onClick = {
                    val dateOk = runCatching { java.time.LocalDate.parse(lessonDateInput); true }.getOrDefault(false)
                    val branchId = if (admin) selectedBranch else user.branchId.orEmpty()
                    if (!dateOk || branchId.isBlank() || lessonClassInput.isBlank() || lessonTitleInput.isBlank() || lessonObjectivesInput.isBlank()) {
                        lessonMessage = "Enter a valid date, class, title and learning objectives."
                    } else scope.launch {
                        val id = "lp-" + java.util.UUID.randomUUID().toString()
                        val data = org.json.JSONObject()
                            .put("id", id).put("branchId", branchId)
                            .put("date", lessonDateInput).put("className", lessonClassInput.trim())
                            .put("title", lessonTitleInput.trim()).put("objectives", lessonObjectivesInput.trim())
                            .put("materials", lessonMaterialsInput.trim()).put("teacherName", user.name)
                        runCatching {
                            withContext(Dispatchers.IO) { TinyToesOfflineRepository(context).enqueue("lesson_plan", id, branchId, data = data) }
                        }.onSuccess {
                            lessonRows = listOf(org.json.JSONObject(data.toString())) + lessonRows
                            lessonTitleInput = ""; lessonObjectivesInput = ""; lessonMaterialsInput = ""
                            lessonMessage = "Lesson plan saved and queued for sync."
                        }.onFailure { lessonMessage = it.message ?: "Could not save lesson plan." }
                    }
                }, enabled = !loading) { Text("Save lesson plan") }
                Text("Saved lesson plans", color = DeepPlum, fontWeight = FontWeight.Bold)
                lessonRows.forEach { row ->
                    NativeInfoCard(row.optString("title", "Lesson"), row.optString("date") + " • " + row.optString("className") + "\n" + row.optString("objectives") + (row.optString("materials").takeIf { it.isNotBlank() }?.let { "\nMaterials: " + it } ?: ""))
                }
                if (lessonRows.isEmpty()) Text("No lesson plans recorded for this branch yet.", color = Muted)
                Button(onClick = { scope.launch { loadSection("Lesson Planner") } }, enabled = !loading) { Text("Refresh lesson plans") }
            } else if (section == "Attendance") {
                OutlinedTextField(
                    value = attendanceDate, onValueChange = { attendanceDate = it },
                    label = { Text("Date (YYYY-MM-DD)") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (admin && branches.isNotEmpty()) {
                    Text("Selected branch: ${branches.firstOrNull { it.id == selectedBranch }?.name ?: "Not selected"}", color = Muted)
                }
                Button(onClick = { scope.launch { loadSection("Attendance") } }, enabled = !loading) { Text("Load attendance") }
                if (attendanceSummary.isNotBlank()) NativeInfoCard("Attendance", attendanceSummary)
                attendanceRows.forEachIndexed { index, row ->
                    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(12.dp)) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(row.fullName, color = DeepPlum, fontWeight = FontWeight.SemiBold)
                            Text(row.className, color = Muted, style = MaterialTheme.typography.labelSmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                listOf("present", "absent", "late", "excused").forEach { choice ->
                                    FilterChip(
                                        selected = row.status == choice,
                                        onClick = {
                                            attendanceRows = attendanceRows.toMutableList().also {
                                                it[index] = row.copy(status = choice)
                                            }
                                        },
                                        label = { Text(choice.replaceFirstChar { it.uppercase() }) }
                                    )
                                }
                            }
                            OutlinedTextField(
                                value = row.notes,
                                onValueChange = { value ->
                                    attendanceRows = attendanceRows.toMutableList().also {
                                        it[index] = row.copy(notes = value)
                                    }
                                },
                                label = { Text("Attendance note (optional)") },
                                modifier = Modifier.fillMaxWidth(),
                                minLines = 1,
                                maxLines = 2
                            )
                        }
                    }
                }
                if (attendanceRows.isNotEmpty()) {
                    Button(onClick = {
                        scope.launch {
                            loading = true
                            error = ""
                            try {
                                val parsedDate = java.time.LocalDate.parse(attendanceDate)
                                val branchId = if (admin) selectedBranch else user.branchId.orEmpty()
                                require(branchId.isNotBlank()) { "Select a branch before saving attendance." }
                                val repository = TinyToesOfflineRepository(context)
                                withContext(Dispatchers.IO) {
                                    attendanceRows.forEach { item ->
                                        val recordId = "attendance_${item.learnerId}_${parsedDate}"
                                        val data = org.json.JSONObject()
                                            .put("id", recordId)
                                            .put("branchId", branchId)
                                            .put("learnerId", item.learnerId)
                                            .put("date", parsedDate.toString())
                                            .put("status", item.status)
                                            .put("notes", item.notes)
                                        repository.enqueue("attendance", recordId, branchId, data = data)
                                    }
                                }
                                attendanceSummary = "Attendance for ${attendanceRows.size} learners saved on this device and queued for automatic synchronisation."
                            } catch (e: Exception) {
                                error = e.message ?: "Could not save attendance."
                            }
                            loading = false
                        }
                    }, enabled = !loading) { Text("Save attendance") }
                }
            } else if (section == "Reception & Pickup") {
                if (user.role == "receptionist") {
                    Text("Record reception activity", color = DeepPlum, fontWeight = FontWeight.Bold)
                    Text("Save visitors, enquiries, appointments, calls and collections. Entries are queued offline and shared with authorised school managers after sync.", color = Muted, style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(value = receptionEntryDate, onValueChange = { receptionEntryDate = it }, label = { Text("Activity date (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Text("Activity type", color = DeepPlum, fontWeight = FontWeight.SemiBold)
                    listOf("Visitor", "Enquiry", "Appointment", "Call", "Collection").forEach { kind ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = receptionEntryKind == kind, onClick = { receptionEntryKind = kind })
                            Text(kind, color = Ink)
                        }
                    }
                    OutlinedTextField(value = receptionEntryName, onValueChange = { receptionEntryName = it.take(120) }, label = { Text("Visitor / parent / learner name") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = receptionEntryDetails, onValueChange = { receptionEntryDetails = it.take(1000) }, label = { Text("Details / purpose / follow-up") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
                    Text("Activity status", color = DeepPlum, fontWeight = FontWeight.SemiBold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = receptionEntryStatus == "Open", onClick = { receptionEntryStatus = "Open" })
                        Text("Open", color = Ink)
                        RadioButton(selected = receptionEntryStatus == "Completed", onClick = { receptionEntryStatus = "Completed" })
                        Text("Completed", color = Ink)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = receptionNeedsAdmin, onCheckedChange = { receptionNeedsAdmin = it })
                        Text("Requires admin action", color = Ink)
                    }
                    if (receptionEntryMessage.isNotBlank()) Text(receptionEntryMessage, color = Plum)
                    Button(onClick = {
                        scope.launch {
                            loading = true
                            try {
                                val date = java.time.LocalDate.parse(receptionEntryDate)
                                val branchId = user.branchId.orEmpty()
                                require(branchId.isNotBlank()) { "Your receptionist account has no assigned branch." }
                                require(receptionEntryName.isNotBlank()) { "Enter the visitor, parent or learner name." }
                                val id = "rec-" + java.util.UUID.randomUUID().toString()
                                val data = org.json.JSONObject()
                                    .put("id", id)
                                    .put("branchId", branchId)
                                    .put("kind", receptionEntryKind.lowercase())
                                    .put("date", date.toString())
                                    .put("name", receptionEntryName.trim())
                                    .put("details", receptionEntryDetails.trim())
                                    .put("status", receptionEntryStatus)
                                    .put("adminStatus", if (receptionNeedsAdmin) "pending" else "none")
                                    .put("requiresAdminAction", receptionNeedsAdmin)
                                    .put("recordedBy", user.name)
                                    .put("createdAt", java.time.Instant.now().toString())
                                withContext(Dispatchers.IO) {
                                    TinyToesOfflineRepository(context).enqueue("reception_record", id, branchId, data = data)
                                }
                                receptionActivityRows = listOf(org.json.JSONObject(data.toString()).put("_record_id", id).put("_branch_id", branchId)) + receptionActivityRows
                                receptionEntryName = ""
                                receptionEntryDetails = ""
                                receptionNeedsAdmin = false
                                receptionEntryMessage = "Reception activity saved and queued for sync."
                            } catch (e: Exception) {
                                receptionEntryMessage = e.message ?: "Could not save reception activity."
                            }
                            loading = false
                        }
                    }, enabled = !loading && receptionEntryName.isNotBlank()) { Text("Save reception activity") }
                }
                Text("Reception activity summary", color = DeepPlum, fontWeight = FontWeight.Bold)
                OutlinedTextField(value = receptionSummaryDate, onValueChange = { receptionSummaryDate = it }, label = { Text("Summary date (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                val dailyReceptionRows = receptionActivityRows.filter { row ->
                    row.optString("date").ifBlank { row.optString("createdAt").ifBlank { row.optString("created_at") } }.take(10) == receptionSummaryDate
                }
                val receptionCount: (String) -> Int = { key -> dailyReceptionRows.count { it.optString("kind").contains(key, ignoreCase = true) } }
                val pendingAdmin = dailyReceptionRows.count { it.optString("adminStatus").ifBlank { it.optString("admin_status") }.lowercase() in setOf("pending", "pending_admin", "needs_admin") }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { NativeMetricCard("Visitors", receptionCount("visitor").toString(), Modifier.weight(1f)); NativeMetricCard("Enquiries", receptionCount("enquir").toString(), Modifier.weight(1f)) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { NativeMetricCard("Appointments", receptionCount("appointment").toString(), Modifier.weight(1f)); NativeMetricCard("Calls", receptionCount("call").toString(), Modifier.weight(1f)) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { NativeMetricCard("Collections", receptionCount("collection").toString(), Modifier.weight(1f)); NativeMetricCard("Pending admin", pendingAdmin.toString(), Modifier.weight(1f)) }
                Text("Reception register", color = DeepPlum, fontWeight = FontWeight.Bold)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("All", "Visitors", "Enquiries", "Appointments").forEach { filter ->
                        FilterChip(selected = receptionRegisterFilter == filter, onClick = { receptionRegisterFilter = filter }, label = { Text(filter) })
                    }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("Calls", "Collections", "Pickups").forEach { filter ->
                        FilterChip(selected = receptionRegisterFilter == filter, onClick = { receptionRegisterFilter = filter }, label = { Text(filter) })
                    }
                }
                val receptionFilterKey = when (receptionRegisterFilter) {
                    "Visitors" -> "visitor"
                    "Enquiries" -> "enquir"
                    "Appointments" -> "appointment"
                    "Calls" -> "call"
                    "Collections" -> "collection"
                    "Pickups" -> "pickup"
                    else -> ""
                }
                val filteredReceptionRecords = receptionActivityRows.filter { row ->
                    receptionFilterKey.isBlank() || row.optString("kind").contains(receptionFilterKey, true)
                }
                if (filteredReceptionRecords.isEmpty()) Text("No reception records match this filter.", color = Muted)
                filteredReceptionRecords.forEach { row ->
                    val title = row.optString("kind").replace('_', ' ').replaceFirstChar { it.uppercase() }.ifBlank { "Reception activity" }
                    val person = row.optString("name").ifBlank { row.optString("visitorName").ifBlank { row.optString("learner") } }
                    NativeInfoCard(title, listOfNotNull(
                        person.takeIf { it.isNotBlank() },
                        row.optString("date").ifBlank { row.optString("createdAt").take(10) }.takeIf { it.isNotBlank() },
                        row.optString("status").takeIf { it.isNotBlank() },
                        row.optString("details").ifBlank { row.optString("message").ifBlank { row.optString("purpose") } }.takeIf { it.isNotBlank() }
                    ).joinToString("\n"))
                }
                Text("Pickup QR settings", color = DeepPlum, fontWeight = FontWeight.Bold)
                Text("This saved validity choice is used for QR tokens generated from this device across all branches. A six-digit PIN check and staff release confirmation remain mandatory.", color = Muted, style = MaterialTheme.typography.bodySmall)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("1", "6", "12", "24", "48", "72").forEach { hours ->
                        FilterChip(selected = pickupQrValidityHours == hours, onClick = { pickupQrValidityHours = hours; context.getSharedPreferences("tinytoes_pickup_settings", android.content.Context.MODE_PRIVATE).edit().putString("validity_hours", hours).apply() }, label = { Text(hours + "h") })
                    }
                }
                Text("Approved pickup authorisations", color = DeepPlum, fontWeight = FontWeight.Bold)
                Text("Generate QR codes for approved authorisations. Default validity is 24 hours. A valid PIN check never replaces staff confirmation.", color = Muted, style = MaterialTheme.typography.bodySmall)
                Button(onClick = { scope.launch { loadSection("Reception & Pickup") } }, enabled = !loading) { Text("Refresh pickup register") }
                if (receptionRows.isEmpty() && !loading) Text("No approved pickup authorisations were found.", color = Muted)
                receptionRows.forEach { record ->
                    val recordId = record.optString("_record_id")
                    val learner = record.optString("learner").ifBlank { "Learner not specified" }
                    val collector = record.optString("name").ifBlank { "Authorised collector" }
                    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(14.dp)) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Text(learner, color = DeepPlum, fontWeight = FontWeight.Bold)
                            Text("Collector: $collector", color = Muted, style = MaterialTheme.typography.bodySmall)
                            if (admin || user.role == "receptionist") {
                            Button(onClick = {
                                scope.launch {
                                    loading = true
                                    error = ""
                                    try {
                                        val issued = withContext(Dispatchers.IO) { api.issuePickupQr(recordId, pickupQrValidityHours.toIntOrNull() ?: 24) }
                                        qrToken = issued.optString("token")
                                        qrExpiry = issued.optString("expires_at")
                                        qrLearnerName = issued.optString("learner_name", learner)
                                    } catch (e: Exception) { error = e.message ?: "Could not issue pickup QR." }
                                    loading = false
                                }
                            }, enabled = !loading && recordId.isNotBlank()) { Text("Generate QR") }
                            OutlinedButton(onClick = {
                                scope.launch {
                                    loading = true
                                    try { withContext(Dispatchers.IO) { api.revokePickupQr(recordId) }; qrToken = "" }
                                    catch (e: Exception) { error = e.message ?: "Could not revoke QR." }
                                    loading = false
                                }
                            }, enabled = !loading && recordId.isNotBlank()) { Text("Revoke QR") }
                            }
                        }
                    }
                }
                Text("Staff verification", color = DeepPlum, fontWeight = FontWeight.Bold)
                Text("Enter the QR token obtained from the scanned code, then verify the collector's six-digit PIN. A successful check is not permission to release the learner.", color = Muted, style = MaterialTheme.typography.bodySmall)
                Button(onClick = {
                    val activity = context as? android.app.Activity
                    if (activity == null) {
                        pickupVerifyResult = "Camera scanner is unavailable in this screen."
                    } else {
                        val options = ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                            .setPrompt("Scan the authorised pickup QR code")
                            .setBeepEnabled(false)
                            .setOrientationLocked(false)
                        pickupScanLauncher.launch(options.createScanIntent(activity))
                    }
                }, enabled = !loading) { Text("Scan pickup QR with camera") }
                OutlinedTextField(value = pickupTokenInput, onValueChange = { pickupTokenInput = it.trim() }, label = { Text("Scanned QR token (or enter manually)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = pickupPinInput, onValueChange = { pickupPinInput = it.filter(Char::isDigit).take(6) }, label = { Text("Six-digit pickup PIN") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                Button(onClick = {
                    scope.launch {
                        loading = true
                        pickupVerifyResult = ""
                        try {
                            val result = withContext(Dispatchers.IO) { api.verifyPickupQr(pickupTokenInput, pickupPinInput) }
                            pickupVerifyResult = result.optString("message", "PIN verified. Staff confirmation is still required.")
pickupVerifiedIdentity = if (result.optBoolean("verified") && !result.optBoolean("release_authorized")) "Learner: " + result.optString("learner_name") + "\nCollector: " + result.optString("collector_name") + "\nRelationship: " + result.optString("relationship") + "\nRelease status: NOT AUTHORISED" else ""
                             pickupCanConfirmRelease = result.optBoolean("verified") && !result.optBoolean("release_authorized")
                        } catch (e: Exception) {
                            pickupVerifyResult = e.message ?: "Pickup verification failed."
                            pickupVerifiedIdentity = ""
                        }
                        loading = false
                    }
                }, enabled = !loading && pickupTokenInput.length >= 30 && pickupPinInput.length == 6) { Text("Verify pickup PIN") }
                if (pickupVerifyResult.isNotBlank()) NativeInfoCard("Pickup verification", pickupVerifyResult + if (pickupVerifiedIdentity.isNotBlank()) "\n" + pickupVerifiedIdentity else "")
                if (pickupCanConfirmRelease) {
                    Text("Only tap after physically checking that the learner is being handed to the verified collector.", color = Muted, style = MaterialTheme.typography.bodySmall)
                    Button(onClick = {
                        scope.launch {
                            loading = true
                            try {
                                val result = withContext(Dispatchers.IO) { api.confirmPickupRelease(pickupTokenInput) }
                                pickupVerifyResult = result.optString("message", "Collection confirmed and recorded.")
                                pickupVerifiedIdentity += "\nRelease status: COLLECTED — CONFIRMED"
                                pickupCanConfirmRelease = false
                                pickupTokenInput = ""
                                pickupPinInput = ""
                            } catch (e: Exception) {
                                pickupVerifyResult = e.message ?: "Could not confirm learner release."
                            }
                            loading = false
                        }
                    }, enabled = !loading && pickupTokenInput.length >= 30) { Text("Confirm learner has been released") }
                }
                if (qrToken.isNotBlank()) {
                    NativeInfoCard("Pickup QR for $qrLearnerName", "Expires: $qrExpiry\nStaff must still confirm collection before learner release.")
                    NativeQrImage(qrToken)
                    Text("Private QR token: $qrToken", color = Muted, style = MaterialTheme.typography.labelSmall)
                }
            } else if (section == "Branch Performance") {
                Text("Weekly branch performance", color = DeepPlum, fontWeight = FontWeight.Bold)
                Text("Review branch strengths and areas needing attention. New weekly reminders appear here for the Owner/Admin.", color = Muted, style = MaterialTheme.typography.bodySmall)
                Button(onClick = { scope.launch { loadSection("Branch Performance") } }, enabled = !loading) { Text("Refresh weekly performance") }
                if (performancePeriod.isNotBlank()) Text("Period: $performancePeriod", color = Muted, style = MaterialTheme.typography.labelMedium)
                if (performanceBranches.isEmpty()) NativeInfoCard("No branch results", "There are no active branch performance records for this period yet.")
                performanceBranches.forEachIndexed { index, branch -> NativeBranchPerformanceCard(branch, index + 1) }
                Text("Weekly review reminders", color = DeepPlum, fontWeight = FontWeight.Bold)
                if (weeklyReviews.isEmpty()) Text("No weekly review reminders are available yet.", color = Muted)
                weeklyReviews.forEach { review ->
                    val reviewId = review.optString("id")
                    val isRead = review.optString("read_at").isNotBlank()
                    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(12.dp)) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Text(review.optString("title").ifBlank { "Weekly branch review" }, color = DeepPlum, fontWeight = FontWeight.Bold)
                            Text(review.optString("message"), color = Muted, style = MaterialTheme.typography.bodySmall)
                            Text("Week: " + review.optString("week_key") + " • " + review.optString("created_at"), color = Muted, style = MaterialTheme.typography.labelSmall)
                            if (!isRead && reviewId.isNotBlank()) {
                                TextButton(onClick = {
                                    scope.launch {
                                        try {
                                            withContext(Dispatchers.IO) { api.markWeeklyReviewRead(reviewId) }
                                            weeklyReviews = weeklyReviews.map { item ->
                                                if (item.optString("id") == reviewId) org.json.JSONObject(item.toString()).put("read_at", java.time.Instant.now().toString()) else item
                                            }
                                        } catch (e: Exception) { error = e.message ?: "Could not mark review as read." }
                                    }
                                }) { Text("Mark as read") }
                            } else {
                                Text("Read", color = Color(0xFF047857), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
            if (loading) CircularProgressIndicator(color = Plum, modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
            if (error.isNotBlank()) Text(error, color = Color(0xFFB42318), style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = onSignOut, modifier = Modifier.fillMaxWidth()) { Text("Sign Out") }
        }
    }
}

@Composable
private fun NativeInfoCard(title: String, detail: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, color = DeepPlum, fontWeight = FontWeight.Bold)
            Text(detail.ifBlank { "No additional details" }, color = Muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}


@Composable
private fun NativeBranchPerformanceCard(branch: org.json.JSONObject, displayRank: Int) {
    val name = branch.optString("name").ifBlank { "Branch" }
    val status = branch.optString("status").ifBlank { "Not enough data" }
    val rate = if (branch.isNull("attendanceRate")) "N/A" else branch.optInt("attendanceRate").toString() + "%"
    val score = if (branch.isNull("score")) "N/A" else branch.optString("score")
    val payments = branch.optLong("paymentsMinor", 0L) / 100.0
    val expenses = branch.optLong("expensesMinor", 0L) / 100.0
    val strengths = branch.optJSONArray("strengths")
    val attention = branch.optJSONArray("attention")
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(name, color = DeepPlum, fontWeight = FontWeight.Bold)
                    Text("Rank " + branch.optInt("rank", displayRank) + " | Score " + score, color = Muted, style = MaterialTheme.typography.labelSmall)
                }
                Text(status, color = when (status) {
                    "Strong" -> Color(0xFF047857)
                    "Needs attention" -> Color(0xFFB45309)
                    else -> Color(0xFF0369A1)
                }, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
            }
            HorizontalDivider(color = Color(0xFFE2E8F0))
            Text("Attendance", color = DeepPlum, fontWeight = FontWeight.SemiBold)
            Text(rate + " attendance | " + branch.optInt("present") + " present | " + branch.optInt("late") + " late | " + branch.optInt("absent") + " absent | " + branch.optInt("attendanceTotal") + " recorded", color = Muted, style = MaterialTheme.typography.bodySmall)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Learners / Staff", color = Muted, style = MaterialTheme.typography.labelSmall)
                    Text(branch.optInt("learners").toString() + " / " + branch.optInt("staff"), color = DeepPlum, fontWeight = FontWeight.Bold)
                }
                Column(Modifier.weight(1f)) {
                    Text("Payments / Expenses", color = Muted, style = MaterialTheme.typography.labelSmall)
                    Text(String.format(java.util.Locale.US, "$%.2f / $%.2f", payments, expenses), color = DeepPlum, fontWeight = FontWeight.Bold)
                }
            }
            Text("Reception: " + branch.optInt("receptionCount") + " | Pending approvals: " + branch.optInt("pendingApprovals"), color = Muted, style = MaterialTheme.typography.bodySmall)
            if (strengths != null && strengths.length() > 0) {
                Text("Strengths", color = Color(0xFF047857), fontWeight = FontWeight.SemiBold)
                for (i in 0 until strengths.length()) Text("- " + strengths.optString(i), color = Muted, style = MaterialTheme.typography.bodySmall)
            }
            if (attention != null && attention.length() > 0) {
                Text("Needs attention", color = Color(0xFFB45309), fontWeight = FontWeight.SemiBold)
                for (i in 0 until attention.length()) Text("- " + attention.optString(i), color = Muted, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun NativeQrImage(token: String) {
    val bitmap = remember(token) {
        runCatching {
            val matrix = QRCodeWriter().encode(token, BarcodeFormat.QR_CODE, 560, 560)
            Bitmap.createBitmap(560, 560, Bitmap.Config.RGB_565).also { image ->
                for (x in 0 until 560) for (y in 0 until 560) {
                    image.setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
                }
            }
        }.getOrNull()
    }
    if (bitmap != null) {
        Image(bitmap.asImageBitmap(), contentDescription = "Pickup authorisation QR code", modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp))
    } else {
        Text("QR image could not be generated on this device.", color = Color(0xFFB42318))
    }
}

@Composable
private fun NativeMetricCard(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier, colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(12.dp)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(value, color = DeepPlum, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(label, color = Muted, style = MaterialTheme.typography.labelSmall)
        }
    }
}


private fun writeReceiptPdf(
    context: android.content.Context,
    uri: Uri,
    receipt: org.json.JSONObject,
    learnerName: String,
    branchName: String
) {
    val document = PdfDocument()
    try {
        val pageWidth = 595
        val pageHeight = 842
        val page = document.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, 1).create())
        val canvas = page.canvas
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(100, 24, 32)
            textSize = 22f
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.DKGRAY
            textSize = 11f
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
        }
        val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.BLACK
            textSize = 12f
        }
        val logo = android.graphics.BitmapFactory.decodeResource(context.resources, R.drawable.tinytoes_logo)
        if (logo != null) {
            canvas.drawBitmap(logo, null, android.graphics.Rect(48, 28, 100, 80), Paint(Paint.ANTI_ALIAS_FLAG))
        }
        var y = 60f
        canvas.drawText("TINY TOES DAYCARE & PRE-SCHOOL", 116f, y, titlePaint)
        y += 28f
        if (branchName.isNotBlank()) {
            canvas.drawText(branchName, 116f, y, valuePaint)
            y += 22f
        }
        y = maxOf(y, 96f)
        canvas.drawLine(48f, y, 547f, y, valuePaint)
        y += 34f
        canvas.drawText("PAYMENT RECEIPT", 48f, y, titlePaint)
        y += 38f
        fun line(label: String, value: String) {
            canvas.drawText(label, 48f, y, labelPaint)
            canvas.drawText(value.take(64), 190f, y, valuePaint)
            y += 27f
        }
        line("Receipt number", receipt.optString("receiptNo").ifBlank { receipt.optString("receiptNumber") })
        line("Date", receipt.optString("date"))
        line("Learner", learnerName.ifBlank { receipt.optString("learnerId") })
        line("Received from", receipt.optString("receivedFrom"))
        line("Payment purpose", receipt.optString("forText").ifBlank { receipt.optString("description") })
        line("Payment method", receipt.optString("paymentMethod"))
        line("Recorded by", receipt.optString("recordedBy"))
        line("Status", receipt.optString("status").ifBlank { "Paid" })
        y += 16f
        canvas.drawLine(48f, y, 547f, y, valuePaint)
        y += 38f
        val amount = receipt.optLong("totalCents", receipt.optLong("amount_minor")) / 100.0
        canvas.drawText("TOTAL RECEIVED: $" + "%.2f".format(java.util.Locale.US, amount), 48f, y, titlePaint)
        y += 54f
        canvas.drawText("Thank you for your payment.", 48f, y, valuePaint)
        canvas.drawText("Keep this receipt for your records.", 48f, y + 22f, valuePaint)
        document.finishPage(page)
        logo?.recycle()
        context.contentResolver.openOutputStream(uri)?.use { output -> document.writeTo(output) }
            ?: error("Could not open the selected destination.")
    } finally {
        document.close()
    }
}

private fun writeExpenseReportPdf(
    context: android.content.Context,
    uri: Uri,
    fromDate: String,
    toDate: String,
    rows: List<org.json.JSONObject>
) {
    val start = java.time.LocalDate.parse(fromDate)
    val end = java.time.LocalDate.parse(toDate)
    require(!start.isAfter(end)) { "The report date range is invalid." }
    val filtered = rows.filter { row ->
        val date = runCatching { java.time.LocalDate.parse(row.optString("date")) }.getOrNull()
        date != null && !date.isBefore(start) && !date.isAfter(end)
    }
    val document = PdfDocument()
    val pageWidth = 595
    val pageHeight = 842
    val margin = 42f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.BLACK; textSize = 10f }
    val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(100, 24, 32); textSize = 18f; typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD) }
    val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.DKGRAY; textSize = 10f; typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD) }
    val totalCents = filtered.sumOf { it.optLong("amountCents", it.optLong("amount_minor", 0L)) }
    var pageNumber = 1
    var page = document.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
    var canvas: Canvas = page.canvas
    var y = 52f
    fun header() {
        canvas.drawText("TINY TOES DAYCARE & PRE-SCHOOL", margin, y, titlePaint); y += 25f
        canvas.drawText("Expense report: $fromDate to $toDate", margin, y, paint); y += 26f
        canvas.drawText("DATE", margin, y, headerPaint)
        canvas.drawText("DESCRIPTION / CATEGORY", 125f, y, headerPaint)
        canvas.drawText("AMOUNT (USD)", 465f, y, headerPaint)
        y += 9f
        canvas.drawLine(margin, y, pageWidth - margin, y, paint); y += 18f
    }
    header()
    filtered.forEach { row ->
        if (y > pageHeight - 90f) {
            document.finishPage(page)
            pageNumber++
            page = document.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
            canvas = page.canvas
            y = 52f
            header()
        }
        val description = row.optString("description").ifBlank { "Expense" }.take(42)
        val category = row.optString("category").take(28)
        val cents = row.optLong("amountCents", row.optLong("amount_minor", 0L))
        canvas.drawText(row.optString("date").take(10), margin, y, paint)
        canvas.drawText(description, 125f, y, paint)
        canvas.drawText(category, 125f, y + 13f, paint)
        canvas.drawText("$" + "%.2f".format(java.util.Locale.US, cents / 100.0), 465f, y, paint)
        y += 29f
    }
    if (y > pageHeight - 75f) {
        document.finishPage(page)
        pageNumber++
        page = document.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
        canvas = page.canvas
        y = 52f
    }
    y += 8f
    canvas.drawLine(margin, y, pageWidth - margin, y, paint)
    y += 22f
    canvas.drawText("TOTAL: $" + "%.2f".format(java.util.Locale.US, totalCents / 100.0), margin, y, titlePaint)
    canvas.drawText("Entries: ${filtered.size}", margin, y + 22f, paint)
    document.finishPage(page)
    try {
        context.contentResolver.openOutputStream(uri)?.use { output -> document.writeTo(output) }
            ?: error("Could not open the selected destination.")
    } finally {
        document.close()
    }
}
