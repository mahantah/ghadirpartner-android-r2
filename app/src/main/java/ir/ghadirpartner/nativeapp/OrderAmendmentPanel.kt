package ir.ghadirpartner.nativeapp

import androidx.compose.foundation.layout.Row
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Let the customer review and respond to the latest amendment independently of the checkout. */
@Composable
internal fun OrderAmendmentPanel(api: ApiClient, order: JSONObject, onResolved: () -> Unit) {
    val orderId = order.i("id")
    val orderUpdatedAt = order.s("updated_at")
    val repository = remember(api) { OrderFollowupRepository(api) }
    val scope = rememberCoroutineScope()
    var amendment by remember(orderId) { mutableStateOf<JSONObject?>(null) }
    var decision by rememberSaveable(orderId) { mutableStateOf("") }
    var busy by remember(orderId) { mutableStateOf(false) }
    var error by remember(orderId) { mutableStateOf("") }
    var refresh by remember(orderId) { mutableIntStateOf(0) }
    LaunchedEffect(repository, orderId, orderUpdatedAt, refresh) {
        try {
            amendment = repository.read(orderId).optJSONObject("amendment")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (amendment != null) error = "اصلاحیهٔ تازه دریافت نشد. دوباره تلاش کنید."
        }
    }
    val entry = amendment ?: return
    val status = when (entry.s("status")) {
        "pending" -> "در انتظار پاسخ شما"
        "accepted" -> "تأیید شما ثبت شد. شرکت رسیدگی مالی و ارسال را پیگیری می‌کند."
        "rejected" -> "شما این اصلاحیه را رد کردید."
        else -> return
    }
    GlassSurface {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text("اصلاحیهٔ سفارش · نسخهٔ " + faNumber(entry.i("version")), color = Ink, fontWeight = FontWeight.Bold)
            Text(status, color = Ink)
            Text(entry.s("reason"), color = Ink)
            Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                listOf(order to "سفارش قبل", entry to "اصلاحیه سفارش جدید").forEachIndexed { index, (snapshot,title) ->
                    ApprovedSurface(Modifier.weight(1f)) {
                        Column(Modifier.padding(10.dp), verticalArrangement=Arrangement.spacedBy(6.dp)) {
                            Text(title, color=ApprovedPalette.ink,fontWeight=FontWeight.Bold)
                            Text(formatMoney(if(index==0) entry.l("previous_total") else entry.l("total"))+" تومان", color=Orange)
                            for (row in snapshot.arr("items").objects()) {
                                val quantity = if(row.has("quantity")) row.i("quantity") else row.i("qty")
                                Text(row.s("product")+" × "+faNumber(quantity),fontSize=13.sp)
                                Text(formatMoney(row.l("unit"))+" تومان",color=Muted,fontSize=12.sp)
                            }
                            for (field in listOf("invoice","shipping","address")) {
                                if(snapshot.s(field).isNotBlank()) Text(snapshot.s(field),fontSize=12.sp)
                            }
                            for ((key,label) in listOf("cash_amount" to "نقد","check_amount" to "چک","credit_amount" to "اعتبار","wallet_amount" to "کیف پول")) {
                                val amount=snapshot.obj("settlement").l(key)
                                if(amount>0L) Text(label+" "+formatMoney(amount),fontSize=12.sp)
                            }
                        }
                    }
                }
            }
            if (error.isNotBlank()) {
                Text(error, color = Danger)
                TextButton(onClick = { error = ""; refresh++ }, enabled = !busy) { Text("به‌روزرسانی اصلاحیه") }
            }
            if (entry.s("status") == "pending") {
                GhadirButton("تأیید اصلاحیه", { decision = "accept_amendment:" + entry.s("id") }, enabled = !busy)
                GhadirButton("رد اصلاحیه", { decision = "reject_amendment:" + entry.s("id") }, secondary = true, enabled = !busy)
            }
        }
    }
    val decisionId = decision.substringAfter(':', "")
    if (decisionId.isNotEmpty() && decisionId == entry.s("id") && entry.s("status") == "pending") {
        val action = decision.substringBefore(':')
        val accept = action == "accept_amendment"
        AlertDialog(
            onDismissRequest = { if (!busy) decision = "" },
            title = { Text(if (accept) "تأیید اصلاحیهٔ سفارش" else "رد اصلاحیهٔ سفارش") },
            text = { Text(if (accept) "تأیید شما برای رسیدگی مالی و ارسال به شرکت اعلام می‌شود." else "رد اصلاحیه به شرکت اعلام می‌شود.") },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    scope.launch {
                        busy = true
                        try {
                            val result = repository.send(orderId, action, JSONObject().put("amendment_id", decisionId))
                            amendment = result.optJSONObject("amendment")
                            error = ""
                            decision = ""
                            onResolved()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            error = e.message ?: "ثبت پاسخ انجام نشد."
                            decision = ""
                        } finally {
                            busy = false
                        }
                    }
                }) { Text(if (accept) "ثبت تأیید" else "ثبت رد") }
            },
            dismissButton = { TextButton(onClick = { decision = "" }, enabled = !busy) { Text("انصراف") } },
        )
    }
}
