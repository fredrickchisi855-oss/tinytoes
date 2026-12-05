package zw.co.tinytoes.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.room.Room
import zw.co.tinytoes.app.data.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

private val Plum = Color(0xFF3C1B4C)
private val Crimson = Color(0xFFC62828)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val db = Room.databaseBuilder(applicationContext, TinyToesDatabase::class.java, "tiny-toes.db").build()
        setContent { MaterialTheme(colorScheme = lightColorScheme(primary = Plum, secondary = Crimson)) { TinyToesApp(db) } }
    }
}

@Composable
private fun TinyToesApp(db: TinyToesDatabase) {
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(0) }
    var learners by remember { mutableStateOf(emptyList<Learner>()) }
    var receipts by remember { mutableStateOf(emptyList<Receipt>()) }
    var learnerName by remember { mutableStateOf("") }
    var group by remember { mutableStateOf("Daycare") }
    var guardian by remember { mutableStateOf("") }
    var fee by remember { mutableStateOf("120") }
    var receivedFrom by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var purpose by remember { mutableStateOf("School fees") }
    var signature by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("Saved on this device. Works offline.") }

    fun refresh() { scope.launch { learners = db.learnerDao().all(); receipts = db.receiptDao().all() } }
    LaunchedEffect(Unit) { refresh() }

    Scaffold(topBar = {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("Tiny Toes Daycare & Pre-School", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, color = Plum)
            Text("Where Little Minds Grow", color = Plum)
        }
    }, bottomBar = {
        NavigationBar {
            NavigationBarItem(selected = tab == 0, onClick = { tab = 0 }, icon = { }, label = { Text("Receipt") })
            NavigationBarItem(selected = tab == 1, onClick = { tab = 1 }, icon = { }, label = { Text("Learners") })
            NavigationBarItem(selected = tab == 2, onClick = { tab = 2 }, icon = { }, label = { Text("Register") })
        }
    }) { padding ->
        Column(Modifier.padding(padding).padding(horizontal = 16.dp).fillMaxSize()) {
            Text(notice, color = Plum, style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.height(12.dp))
            when (tab) {
                0 -> {
                    Text("NEW RECEIPT", color = Plum, fontWeight = FontWeight.Bold)
                    OutlinedTextField(receivedFrom, { receivedFrom = it }, label = { Text("Received from") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(amount, { amount = it }, label = { Text("Amount (USD)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(purpose, { purpose = it }, label = { Text("For") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(signature, { signature = it }, label = { Text("Signature") }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = {
                        val cents = ((amount.toDoubleOrNull() ?: 0.0) * 100).toLong()
                        if (receivedFrom.isBlank() || cents <= 0 || purpose.isBlank()) { notice = "Enter payer, amount and purpose."; return@Button }
                        scope.launch {
                            val next = (db.receiptDao().highestNumber() ?: 327) + 1
                            val number = next.toString().padStart(4, '0')
                            db.receiptDao().save(Receipt(UUID.randomUUID().toString(), number, SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()), null, receivedFrom.trim(), cents, purpose.trim(), signature.trim()))
                            receivedFrom = ""; amount = ""; signature = ""; refresh()
                            notice = "Receipt $number saved locally. Ready for printing."
                        }
                    }, modifier = Modifier.fillMaxWidth()) { Text("Save Receipt") }
                    Text("Receipt history: ${receipts.size}", modifier = Modifier.padding(top = 16.dp), color = Plum)
                }
                1 -> {
                    Text("LEARNER REGISTER", color = Plum, fontWeight = FontWeight.Bold)
                    OutlinedTextField(learnerName, { learnerName = it }, label = { Text("Learner full name") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(group, { group = it }, label = { Text("Class / Group") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(guardian, { guardian = it }, label = { Text("Parent / Guardian") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(fee, { fee = it }, label = { Text("Term fee (USD)") }, modifier = Modifier.fillMaxWidth())
                    Button(onClick = {
                        if (learnerName.isBlank()) { notice = "Enter learner name."; return@Button }
                        scope.launch { db.learnerDao().save(Learner(UUID.randomUUID().toString(), learnerName.trim(), group.trim(), guardian.trim(), ((fee.toDoubleOrNull() ?: 0.0) * 100).toLong())); learnerName = ""; refresh(); notice = "Learner saved on this device." }
                    }, modifier = Modifier.fillMaxWidth()) { Text("Save Learner") }
                    LazyColumn { items(learners) { item -> ListItem(headlineContent = { Text(item.fullName) }, supportingContent = { Text("${item.groupName} • ${item.guardian}") }) } }
                }
                else -> {
                    Text("RECEIPT REGISTER", color = Plum, fontWeight = FontWeight.Bold)
                    LazyColumn { items(receipts) { item -> ListItem(headlineContent = { Text("No. ${item.receiptNumber} — USD ${"%.2f".format(item.amountCents / 100.0)}") }, supportingContent = { Text("${item.date} • ${item.receivedFrom} • ${item.purpose}") }) } }
                }
            }
        }
    }
}
