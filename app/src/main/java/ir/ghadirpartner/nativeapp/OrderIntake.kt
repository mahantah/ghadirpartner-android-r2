package ir.ghadirpartner.nativeapp

import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.util.Calendar
import java.util.TimeZone

/** Keep manual closure independent of the daily price warning. */
internal data class OrderIntakeState(val enabled:Boolean, val pricesCurrent:Boolean) {
    val message get()=if(!enabled) "سفارش‌گیری موقتاً بسته است. لطفاً بعداً مراجعه کنید."
        else "قیمت‌ها به‌روز نمی‌باشند. ساعت سفارش‌گیری از ۹ صبح تا ۱۸ به وقت تهران است."
}

/** Evaluate both time boundaries in the configured business time zone. */
internal class OrderIntakePolicy(
    private val zone:TimeZone=TimeZone.getTimeZone(BuildConfig.INTAKE_TIME_ZONE),
    private val opening:Int=BuildConfig.INTAKE_OPENING_HOUR,
    private val closing:Int=BuildConfig.INTAKE_CLOSING_HOUR,
) {
    /** Return the price validity at the supplied instant. */
    fun current(now:Long=System.currentTimeMillis()):Boolean {
        val time=Calendar.getInstance(zone).apply { timeInMillis=now }
        return time.get(Calendar.HOUR_OF_DAY) in opening until closing
    }
}

/** Exchange only the public intake status, with a compatibility fallback for older hosts. */
internal class OrderIntakeClient(private val api:ApiClient, private val policy:OrderIntakePolicy=OrderIntakePolicy()) {
    /** Read fresh status so a closure made during checkout is enforced before submission. */
    suspend fun load():OrderIntakeState {
        val data=try { api.request("GET","/api/order-intake",null) as JSONObject }
        catch(failure:ApiException) { if(failure.status==404)return OrderIntakeState(true,policy.current());throw failure }
        require(data.opt("enabled") is Boolean && data.opt("prices_current") is Boolean) {"وضعیت سفارش‌گیری معتبر نیست."}
        return OrderIntakeState(data.getBoolean("enabled"),data.getBoolean("prices_current"))
    }
}

/** Refresh while the screen is visible and preserve a known closure across transient failures. */
@Composable
internal fun rememberOrderIntake(api:ApiClient):OrderIntakeState {
    val policy=remember {OrderIntakePolicy()}
    var state by remember(api) {mutableStateOf(OrderIntakeState(true,policy.current()))}
    LaunchedEffect(api) {
        val client=OrderIntakeClient(api,policy)
        while(true) {
            try {state=client.load()}
            catch(cancelled:CancellationException){throw cancelled}
            catch(_:Exception){state=state.copy(pricesCurrent=policy.current())}
            delay(BuildConfig.INTAKE_REFRESH_MS)
        }
    }
    return state
}

/** Present closure and out-of-hours pricing with the warm warning treatment. */
@Composable
internal fun OrderIntakeNotice(state:OrderIntakeState) {
    ApprovedSurface {Text(state.message,color=if(state.enabled)Warning else Danger,
        modifier=Modifier.padding(16.dp))}
}
