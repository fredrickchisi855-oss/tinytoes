package zw.co.tinytoes.app

import android.content.Context
import android.os.Bundle
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.draw.alpha
import kotlinx.coroutines.delay
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.room.Room
import zw.co.tinytoes.app.data.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.floor

private val Plum = Color(0xFF8F252C)
private val DeepPlum = Color(0xFF641820)
private val Crimson = Color(0xFFA52B35)
private val Surface = Color(0xFFF4F5F8)
private val Groups = listOf("Daycare", "Playgroup", "Pre-School", "Reception")
private val Presets = listOf("Pre-School Fees" to 12000L, "Daycare Fees" to 8500L, "Registration" to 2500L, "Snacks / Meals" to 3000L)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val db = Room.databaseBuilder(applicationContext, TinyToesDatabase::class.java, "tiny-toes.db")
            .addMigrations(TinyToesDatabase.MIGRATION_1_2).build()
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Plum, secondary = Crimson, background = Surface)) {
                NativeSplashGate { TinyToesApp(db, this) }
            }
        }
    }
}

@Composable
private fun NativeSplashGate(content: @Composable () -> Unit) {
    var showSplash by remember { mutableStateOf(true) }
    var fade by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(Unit) {
        delay(3300)
        fade = 0f
        delay(700)
        showSplash = false
    }
    if (showSplash) {
        Box(
            modifier = Modifier.fillMaxSize().background(Color.White).alpha(fade),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier.fillMaxWidth().padding(24.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.tinytoes_logo),
                    contentDescription = "Tiny Toes school logo",
                    modifier = Modifier.fillMaxWidth(0.58f).heightIn(max = 280.dp)
                )
                Text(
                    "Tiny Toes Daycare & Pre-School",
                    color = Color(0xFF641820),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    } else {
        content()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TinyToesApp(db: TinyToesDatabase, host: MainActivity) {
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(0) }
    var learners by remember { mutableStateOf(emptyList<Learner>()) }
    var receipts by remember { mutableStateOf(emptyList<Receipt>()) }
    var settings by remember { mutableStateOf(SchoolSettings()) }
    var notice by remember { mutableStateOf("Saved on this device • Works offline") }

    var date by remember { mutableStateOf(today()) }
    var receiptNo by remember { mutableStateOf("0328") }
    var learnerId by remember { mutableStateOf("") }
    var receivedFrom by remember { mutableStateOf("") }
    var dollars by remember { mutableStateOf("") }
    var cents by remember { mutableStateOf("00") }
    var sumWords by remember { mutableStateOf("") }
    var purpose by remember { mutableStateOf("") }
    var signature by remember { mutableStateOf("") }

    var learnerName by remember { mutableStateOf("") }
    var learnerGroup by remember { mutableStateOf("Daycare") }
    var guardian by remember { mutableStateOf("") }
    var termFee by remember { mutableStateOf("120") }
    var editingLearner by remember { mutableStateOf<String?>(null) }
    var learnerSearch by remember { mutableStateOf("") }
    var registerSearch by remember { mutableStateOf("") }

    fun refresh() {
        scope.launch {
            var currentLearners = db.learnerDao().all()
            var currentReceipts = db.receiptDao().all()
            // Never create demo learners or receipts. Only server-synced or user-entered records are shown.
            learners = currentLearners
            receipts = currentReceipts
            settings = db.settingsDao().get() ?: SchoolSettings().also { db.settingsDao().save(it) }
            if (receiptNo == "0328") receiptNo = settings.nextReceiptNo
        }
    }
    LaunchedEffect(Unit) { refresh() }

    val amountCents = (dollars.toLongOrNull()?.coerceAtLeast(0) ?: 0) * 100 + (cents.toIntOrNull()?.coerceIn(0, 99) ?: 0)
    val totalRegister = receipts.filter { registerSearch.isBlank() || listOf(it.receiptNumber, it.date, it.receivedFrom, it.purpose).any { s -> s.contains(registerSearch, true) } }.sumOf { it.amountCents }

    Scaffold(
        containerColor = Surface,
        topBar = {
            Column(Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 18.dp, vertical = 14.dp)) {
                Text(settings.schoolName, color = Plum, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
                Text(settings.tagline, color = Plum, style = MaterialTheme.typography.bodySmall)
                Text(notice, color = Color(0xFF64748B), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 5.dp))
            }
        },
        bottomBar = {
            NavigationBar(containerColor = Color.White) {
                listOf("Receipt", "Learners", "Register", "More").forEachIndexed { i, label ->
                    NavigationBarItem(selected = tab == i, onClick = { tab = i },
                        icon = { Text(listOf("▤", "♧", "☷", "⚙")[i], color = if (tab == i) Plum else Color.Gray) },
                        label = { Text(label) })
                }
            }
        }
    ) { insets ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(insets)) {
            val contentWidth = if (maxWidth > 760.dp) 720.dp else maxWidth
            Column(
                Modifier.width(contentWidth).align(Alignment.TopCenter).fillMaxHeight()
                    .verticalScroll(rememberScrollState()).padding(horizontal = if (maxWidth > 600.dp) 24.dp else 14.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (tab) {
                    0 -> {
                        SectionTitle("NEW RECEIPT")
                        Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(8.dp)) {
                            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("RECEIPT", color = Plum, fontWeight = FontWeight.Black)
                                    Text("No. $receiptNo", color = Crimson, fontWeight = FontWeight.ExtraBold)
                                }
                                Text(settings.schoolName, color = Plum, fontWeight = FontWeight.ExtraBold)
                                Text(settings.tagline, color = Plum, style = MaterialTheme.typography.bodySmall)
                                Text(listOf(settings.address1, settings.address2, settings.phone, settings.email).filter { it.isNotBlank() }.joinToString(" • "), style = MaterialTheme.typography.labelSmall)
                                DividerLine()
                                AppField("Date (YYYY-MM-DD)", date, { date = it })
                                OutlinedTextField(value = receivedFrom, onValueChange = { receivedFrom = it }, label = { Text("Received From") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(dollars, { dollars = it.filter(Char::isDigit); sumWords = amountWords(dollars.toIntOrNull() ?: 0, cents.toIntOrNull() ?: 0) }, label = { Text("Dollars") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f), singleLine = true)
                                    OutlinedTextField(cents, { cents = it.filter(Char::isDigit).take(2); sumWords = amountWords(dollars.toIntOrNull() ?: 0, cents.toIntOrNull() ?: 0) }, label = { Text("Cents") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f), singleLine = true)
                                }
                                Text("Quick amounts", color = Plum, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                                FlowRowCompat {
                                    Presets.forEach { (label, value) ->
                                        AssistChip(onClick = {
                                            dollars = (value / 100).toString(); cents = (value % 100).toString().padStart(2, '0')
                                            purpose = label; sumWords = amountWords((value / 100).toInt(), (value % 100).toInt())
                                        }, label = { Text(label) })
                                    }
                                }
                                if (learners.isNotEmpty()) {
                                    var expanded by remember { mutableStateOf(false) }
                                    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = !expanded }) {
                                        OutlinedTextField(
                                            value = learners.firstOrNull { it.id == learnerId }?.fullName ?: "Select learner (optional)",
                                            onValueChange = {}, readOnly = true, label = { Text("Learner") },
                                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                                            modifier = Modifier.menuAnchor().fillMaxWidth()
                                        )
                                        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                                            DropdownMenuItem(text = { Text("No learner selected") }, onClick = { learnerId = ""; expanded = false })
                                            learners.forEach { l -> DropdownMenuItem(text = { Text(l.fullName) }, onClick = {
                                                learnerId = l.id; receivedFrom = l.guardian.ifBlank { l.fullName }
                                                purpose = "${l.groupName} Fees"; expanded = false
                                            }) }
                                        }
                                    }
                                }
                                OutlinedTextField(sumWords, { sumWords = it }, label = { Text("The Sum of (in words)") }, modifier = Modifier.fillMaxWidth())
                                OutlinedTextField(purpose, { purpose = it }, label = { Text("For") }, modifier = Modifier.fillMaxWidth())
                                OutlinedTextField(signature, { signature = it }, label = { Text("Signature") }, modifier = Modifier.fillMaxWidth())
                                DividerLine()
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("TOTAL", fontWeight = FontWeight.Black, color = Plum)
                                    Text(money(amountCents), fontWeight = FontWeight.Black, color = Crimson)
                                }
                                Text("With Thanks", color = Plum, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.End))
                            }
                        }
                        Button(onClick = {
                            if (receivedFrom.isBlank() || amountCents <= 0 || purpose.isBlank()) {
                                notice = "Enter payer, amount and purpose."; return@Button
                            }
                            scope.launch {
                                val highest = db.receiptDao().highestNumber() ?: (receiptNo.toIntOrNull()?.minus(1) ?: 327)
                                val next = maxOf(highest + 1, receiptNo.toIntOrNull() ?: 328)
                                val number = next.toString().padStart(4, '0')
                                val rec = Receipt(UUID.randomUUID().toString(), number, date, learnerId.ifBlank { null },
                                    receivedFrom.trim(), amountCents, purpose.trim(), signature.trim(), false,
                                    dollars.toIntOrNull() ?: 0, cents.toIntOrNull() ?: 0,
                                    sumWords.ifBlank { amountWords(dollars.toIntOrNull() ?: 0, cents.toIntOrNull() ?: 0) })
                                db.receiptDao().save(rec)
                                settings = settings.copy(nextReceiptNo = (next + 1).toString().padStart(4, '0'))
                                db.settingsDao().save(settings)
                                receipts = db.receiptDao().all()
                                receiptNo = settings.nextReceiptNo
                                receivedFrom = ""; dollars = ""; cents = "00"; purpose = ""; signature = ""; sumWords = ""; learnerId = ""
                                notice = "Receipt $number saved on this device. You can print it now."
                            }
                        }, modifier = Modifier.fillMaxWidth()) { Text("Save Receipt") }
                        OutlinedButton(onClick = { if (receipts.isNotEmpty()) host.printReceipt(receipts.first()) else notice = "Save a receipt before printing." }, modifier = Modifier.fillMaxWidth()) { Text("Print Latest Saved Receipt") }
                    }
                    1 -> {
                        SectionTitle("LEARNERS & BALANCES")
                        OutlinedTextField(learnerName, { learnerName = it }, label = { Text("Learner full name") }, modifier = Modifier.fillMaxWidth())
                        var groupExpanded by remember { mutableStateOf(false) }
                        ExposedDropdownMenuBox(expanded = groupExpanded, onExpandedChange = { groupExpanded = !groupExpanded }) {
                            OutlinedTextField(learnerGroup, {}, readOnly = true, label = { Text("Class / Group") }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(groupExpanded) }, modifier = Modifier.menuAnchor().fillMaxWidth())
                            ExposedDropdownMenu(groupExpanded, { groupExpanded = false }) {
                                Groups.forEach { DropdownMenuItem(text = { Text(it) }, onClick = { learnerGroup = it; groupExpanded = false }) }
                            }
                        }
                        OutlinedTextField(guardian, { guardian = it }, label = { Text("Parent / Guardian") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(termFee, { termFee = it }, label = { Text("Term fee (USD)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                        Button(onClick = {
                            if (learnerName.isBlank()) { notice = "Enter learner name."; return@Button }
                            scope.launch {
                                db.learnerDao().save(Learner(editingLearner ?: UUID.randomUUID().toString(), learnerName.trim(), learnerGroup, guardian.trim(), ((termFee.toDoubleOrNull() ?: 0.0) * 100).toLong().coerceAtLeast(0)))
                                learnerName = ""; guardian = ""; termFee = "120"; editingLearner = null
                                learners = db.learnerDao().all(); notice = "Learner saved on this device."
                            }
                        }, modifier = Modifier.fillMaxWidth()) { Text(if (editingLearner == null) "Save Learner" else "Update Learner") }
                        OutlinedTextField(learnerSearch, { learnerSearch = it }, label = { Text("Search learners") }, modifier = Modifier.fillMaxWidth())
                        Text("${learners.size} learners", color = Plum, fontWeight = FontWeight.Bold)
                        learners.filter { listOf(it.fullName, it.guardian, it.groupName).any { v -> v.contains(learnerSearch, true) } }.forEach { l ->
                            val paid = receipts.filter { it.learnerId == l.id }.sumOf { it.amountCents }
                            val balance = (l.termFeeCents - paid).coerceAtLeast(0)
                            Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(l.fullName, color = DeepPlum, fontWeight = FontWeight.ExtraBold)
                                    Text("${l.groupName} • ${l.guardian}", style = MaterialTheme.typography.bodySmall)
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("Fee ${money(l.termFeeCents)}"); Text("Paid ${money(paid)}"); Text("Balance ${money(balance)}", color = Crimson, fontWeight = FontWeight.Bold)
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        TextButton(onClick = {
                                            editingLearner = l.id; learnerName = l.fullName; learnerGroup = l.groupName
                                            guardian = l.guardian; termFee = "%.2f".format(Locale.US, l.termFeeCents / 100.0)
                                        }) { Text("Edit") }
                                        TextButton(onClick = {
                                            learnerId = l.id; receivedFrom = l.guardian.ifBlank { l.fullName }; purpose = "${l.groupName} Fees"; tab = 0
                                        }) { Text("Receive Fee") }
                                        TextButton(onClick = { scope.launch { db.learnerDao().delete(l.id); learners = db.learnerDao().all(); notice = "Learner removed." } }) { Text("Delete", color = Crimson) }
                                    }
                                }
                            }
                        }
                    }
                    2 -> {
                        SectionTitle("RECEIPT REGISTER")
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column { Text("RUNNING TOTAL", style = MaterialTheme.typography.labelSmall); Text(money(totalRegister), color = Plum, fontWeight = FontWeight.ExtraBold) }
                            Column(horizontalAlignment = Alignment.End) { Text("RECEIPTS", style = MaterialTheme.typography.labelSmall); Text(receipts.size.toString(), color = Plum, fontWeight = FontWeight.ExtraBold) }
                        }
                        OutlinedTextField(registerSearch, { registerSearch = it }, label = { Text("Search receipt no., payer, date or purpose") }, modifier = Modifier.fillMaxWidth())
                        receipts.filter { listOf(it.receiptNumber, it.date, it.receivedFrom, it.purpose).any { v -> v.contains(registerSearch, true) } }
                            .sortedByDescending { it.receiptNumber.toIntOrNull() ?: 0 }.forEach { r ->
                                Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("No. ${r.receiptNumber}", color = Crimson, fontWeight = FontWeight.Black)
                                            Text(money(r.amountCents), color = Plum, fontWeight = FontWeight.ExtraBold)
                                        }
                                        Text(r.receivedFrom, fontWeight = FontWeight.Bold)
                                        Text("${r.date} • ${r.purpose}", style = MaterialTheme.typography.bodySmall)
                                        Row {
                                            TextButton(onClick = { host.printReceipt(r) }) { Text("View / Print") }
                                            TextButton(onClick = { scope.launch { db.receiptDao().delete(r.id); receipts = db.receiptDao().all(); notice = "Receipt deleted." } }) { Text("Delete", color = Crimson) }
                                        }
                                    }
                                }
                            }
                    }
                    else -> {
                        SectionTitle("MORE • SCHOOL SETUP")
                        OutlinedTextField(settings.schoolName, { settings = settings.copy(schoolName = it) }, label = { Text("School name") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(settings.tagline, { settings = settings.copy(tagline = it) }, label = { Text("Tagline") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(settings.address1, { settings = settings.copy(address1 = it) }, label = { Text("Address line 1") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(settings.address2, { settings = settings.copy(address2 = it) }, label = { Text("Address line 2") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(settings.phone, { settings = settings.copy(phone = it) }, label = { Text("Phone") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(settings.email, { settings = settings.copy(email = it) }, label = { Text("Email") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(settings.nextReceiptNo, { settings = settings.copy(nextReceiptNo = it.filter(Char::isDigit).take(8)) }, label = { Text("Next receipt number") }, modifier = Modifier.fillMaxWidth())
                        Button(onClick = { scope.launch { db.settingsDao().save(settings); receiptNo = settings.nextReceiptNo; notice = "School settings saved." } }, modifier = Modifier.fillMaxWidth()) { Text("Save Settings") }
                        Text("Data is stored locally on this device. Core receipt and learner work does not require internet.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable private fun SectionTitle(value: String) {
    Text(value, color = Plum, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.titleMedium)
}
@Composable private fun DividerLine() { HorizontalDivider(color = Color(0xFFE5E7EB)) }
@Composable private fun AppField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(value, onChange, label = { Text(label) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
}
@Composable private fun FlowRowCompat(content: @Composable RowScope.() -> Unit) { Row(horizontalArrangement = Arrangement.spacedBy(6.dp), content = content) }

private fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
private fun money(cents: Long): String = "$" + String.format(Locale.US, "%.2f", cents / 100.0)

private fun amountWords(dollars: Int, cents: Int): String {
    val ones = listOf("", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine")
    val teens = listOf("Ten", "Eleven", "Twelve", "Thirteen", "Fourteen", "Fifteen", "Sixteen", "Seventeen", "Eighteen", "Nineteen")
    val tens = listOf("", "", "Twenty", "Thirty", "Forty", "Fifty", "Sixty", "Seventy", "Eighty", "Ninety")
    fun under(n0: Int): String {
        var n = n0.coerceIn(0, 999); var out = ""
        if (n >= 100) { out += ones[n / 100] + " Hundred"; n %= 100; if (n > 0) out += " and " }
        if (n >= 20) { out += tens[n / 10]; n %= 10; if (n > 0) out += "-" + ones[n] }
        else if (n >= 10) out += teens[n - 10] else if (n > 0) out += ones[n]
        return out
    }
    var d = dollars.coerceAtLeast(0); val chunks = mutableListOf<String>()
    if (d >= 1_000_000) { chunks += under(d / 1_000_000) + " Million"; d %= 1_000_000 }
    if (d >= 1_000) { chunks += under(d / 1_000) + " Thousand"; d %= 1_000 }
    if (d > 0) chunks += under(d)
    val dp = chunks.joinToString(" ").ifBlank { "Zero" }
    val cp = if (cents == 0) "Zero" else under(cents.coerceIn(0, 99))
    return "$dp ${if (dollars == 1) "Dollar" else "Dollars"} and $cp ${if (cents == 1) "Cent" else "Cents"} Only"
}

private fun MainActivity.printReceipt(receipt: Receipt) {
    val manager = getSystemService(Context.PRINT_SERVICE) as android.print.PrintManager
    manager.print("Tiny Toes Receipt ${receipt.receiptNumber}", ReceiptAdapter(receipt), PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.NA_LETTER).setMinMargins(PrintAttributes.Margins(18, 18, 18, 18)).build())
}

private class ReceiptAdapter(private val receipt: Receipt) : PrintDocumentAdapter() {
    override fun onLayout(oldAttributes: PrintAttributes?, newAttributes: PrintAttributes?, cancellationSignal: CancellationSignal, callback: LayoutResultCallback, extras: android.os.Bundle?) {
        if (cancellationSignal.isCanceled) { callback.onLayoutCancelled(); return }
        callback.onLayoutFinished(PrintDocumentInfo.Builder("tiny-toes-receipt-${receipt.receiptNumber}.pdf").setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).setPageCount(1).build(), true)
    }
    override fun onWrite(pages: Array<out android.print.PageRange>, destination: ParcelFileDescriptor, cancellationSignal: CancellationSignal, callback: WriteResultCallback) {
        val pdf = PdfDocument()
        val page = pdf.startPage(PdfDocument.PageInfo.Builder(612, 792, 1).create())
        val canvas: Canvas = page.canvas
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.BLACK; textSize = 12f }
        val bold = Paint(paint).apply { typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD) }
        var y = 70f
        fun line(value: String, p: Paint = paint, gap: Float = 24f) { canvas.drawText(value.take(85), 48f, y, p); y += gap }
        line("TINY TOES DAYCARE & PRE-SCHOOL", bold, 22f)
        line("\"Where Little Minds Grow\"")
        line("OFFICIAL RECEIPT", bold)
        line("Receipt No: ${receipt.receiptNumber}", bold)
        line("Date: ${receipt.date}")
        y += 12f
        line("Received From: ${receipt.receivedFrom}")
        line("The Sum of: ${receipt.sumWords}")
        line("For: ${receipt.purpose}")
        y += 8f
        line("Amount: ${money(receipt.amountCents)}", bold, 38f)
        line("Signature: ${receipt.signature}")
        line("With Thanks", bold)
        pdf.finishPage(page)
        try { pdf.writeTo(java.io.FileOutputStream(destination.fileDescriptor)); callback.onWriteFinished(arrayOf(android.print.PageRange.ALL_PAGES)) }
        catch (e: Exception) { callback.onWriteFailed(e.message) }
        finally { pdf.close() }
    }
}
