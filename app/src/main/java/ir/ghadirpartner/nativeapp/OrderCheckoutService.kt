package ir.ghadirpartner.nativeapp

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** An explicit customer decision, including the consent captured at checkout. */
internal data class OrderCheckout(
    val lines: List<CartLine>,
    val addressId: String,
    val invoiceType: String,
    val paymentMethod: String,
    val settlement: JSONObject,
    val notes: String,
    val promoCode: String,
    val revisionOrderId: Int = 0,
    val revisionVersion: Int = 0,
    val agentTermsLocked: Boolean = false,
    val suggestedShippingDate: String = "",
    val shippingMethod: String = "",
    val deferredDate: String = "",
)

/** Translates checkout data to the existing authenticated orders API. */
internal class OrderRepository(
    private val api: ApiClient,
) {
    /** Refresh one account-owned order without reusing the short-lived list cache. */
    suspend fun find(orderId: Int): JSONObject {
        val response = api.request("GET", "/api/orders?order_id=$orderId", null)
        val order = when (response) {
            is JSONObject -> response.takeIf { it.i("id") == orderId }
            // Older servers return the account's order list for this query.
            is JSONArray -> response.objects().firstOrNull { it.i("id") == orderId }
            else -> null
        }
        return requireNotNull(order) { "سفارش در دسترس نیست" }
    }

    /** Send one request; only the facade may recover a server-deduplicated preparation failure. */
    suspend fun create(checkout: OrderCheckout, mode: String = "", paymentId: String = ""): JSONObject {
        if(checkout.revisionOrderId==0) {
            val intake=OrderIntakeClient(api).load()
            if(!intake.enabled)throw ApiException(409,intake.message)
        }
        if (mode.isNotEmpty() && CashDepositRows.onlineAmount(checkout.settlement) != checkout.settlement.l("cash_amount")) {
            require(IranKishOrderPayment(api).availability().b("mixed_cash")) { "پرداخت ترکیبی در سرور هنوز فعال نیست." }
        }
        val body = withContext(Dispatchers.Default) {
            requestBody(checkout).apply {
                if (mode.isNotEmpty()) put("online_checkout_mode", mode)
                if (paymentId.isNotEmpty()) put("online_checkout_id", paymentId)
            }
        }
        return api.post("/api/orders/add", body) as JSONObject
    }

    private fun requestBody(checkout: OrderCheckout): JSONObject {
        val items: JSONArray = JSONArray()
        checkout.lines.forEach { line ->
            val item = JSONObject().put("product", line.product).put("qty", line.qty).put("price_key", line.priceKey)
            if (line.panelSwitch.isNotBlank()) item.put("panel_switch", line.panelSwitch)
            items.put(item)
        }
        val settlement = JSONObject(checkout.settlement.toString())
        PaymentProofSelection.prepare(settlement, checkout.paymentMethod)
        settlement.remove("cash_deposit_enabled")
        settlement.remove("draft_non_cash_amounts")
        if (!CashDepositRows.requiresOnline(settlement)) {
            settlement.remove("cash_online_amount")
            settlement.remove("cash_online")
        }
        settlement.remove("upload_proof_later")
        val body: JSONObject =
            JSONObject()
                .put("items", items)
                .put("address_id", checkout.addressId)
                .put("shipping_type",checkout.shippingMethod)
                .put("suggested_shipping_date", checkout.suggestedShippingDate)
                .put("invoice_type", checkout.invoiceType)
                .put("requested_payment_method", checkout.paymentMethod)
                .put("settlement_details", settlement)
                .put("notes", checkout.notes)
                .put("promo_code", checkout.promoCode)
        if (checkout.deferredDate.isNotBlank()) body.put("deferred_date", checkout.deferredDate)
        if (checkout.revisionOrderId > 0) {
            body.put("revision_order_id", checkout.revisionOrderId).put("revision_version", checkout.revisionVersion)
        }
        return body
    }
}

/** The checkout facade; final submission repeats all required customer decisions. */
internal class OrderCheckoutService(
    private val repository: OrderRepository,
) {
    /** Read the latest company/fulfillment result through the same account-scoped repository. */
    suspend fun find(orderId: Int): JSONObject = repository.find(orderId)

    /** Return the first missing required decision without performing network I/O. */
    fun validation(checkout: OrderCheckout): String =
        when {
            checkout.lines.isEmpty() -> "حداقل یک کالا به سفارش اضافه کنید"
            checkout.invoiceType !in listOf("رسمی", "غیررسمی") -> "نوع فاکتور را انتخاب کنید"
            checkout.invoiceType == "غیررسمی" && CashDepositRows.requiresOnline(checkout.settlement) -> "درگاه آنلاین فقط برای فاکتور رسمی فعال است"
            checkout.deferredDate.isNotBlank() && checkout.revisionOrderId == 0 && checkout.paymentMethod == "cash" && !CashDepositRows.requiresOnline(checkout.settlement) && checkout.settlement.l("wallet_amount")==0L -> ""
            checkout.paymentMethod !in listOf("cash", "check", "credit", "mixed") -> "روش تسویه را انتخاب کنید"
            checkout.revisionOrderId == 0 && checkout.lines.any { it.priceKey == "sales_agent" } &&
                (CashDepositRows.requiresOnline(checkout.settlement) || checkout.settlement.l("wallet_amount") > 0L) ->
                "پرداخت آنلاین و کیف پول پس از بررسی تسویه عامل فروش در دسترس است"
            checkout.settlement.b("credit_enabled") &&
                checkout.settlement.optLong("credit_amount") > 0L &&
                checkout.settlement.b("terms_accepted") &&
                checkout.settlement.s("commitment_sha256") != BuildConfig.ORDER_CREDIT_COMMITMENT_SHA256 ->
                "متن تعهد جاری را دوباره تأیید کنید"
            !checkout.agentTermsLocked && AgentSettlementPolicy().changed(checkout.lines,settlementInvoiceTotal(checkout.settlement,checkout.lines.sumOf {it.unit*it.qty}),checkout.settlement) && checkout.settlement.s("agent_change_reason").isBlank() -> "علت درخواست تغییر شرایط عامل فروش را وارد کنید"
            else -> CashDepositRows.error(checkout.settlement).ifBlank {
                settlementError(checkout.paymentMethod, checkout.settlement)
            }
        }

    /** Validate and price the draft before requesting the bank handoff. */
    suspend fun preparePayment(checkout: OrderCheckout): JSONObject {
        val error = validation(checkout)
        require(error.isBlank()) { error }
        // The server reuses the checkout fingerprint. No order or bank debit is submitted here.
        return PaymentPreparationRecovery(BuildConfig.PAYMENT_PREPARATION_RETRY_MS).prepare {
            repository.create(checkout, "prepare")
        }
    }

    /** Validate again before sending the customer order for company review. */
    suspend fun submit(checkout: OrderCheckout, paymentId: String = ""): JSONObject {
        val error: String = validation(checkout)
        require(error.isBlank()) { error }
        return repository.create(checkout, if (CashDepositRows.requiresOnline(checkout.settlement)) "finalize" else "", paymentId)
    }
}

/** A review stage is independent of payment approval and warehouse fulfillment. */
internal data class CompanyReview(
    val label: String,
    val approved: Boolean,
    val stopped: Boolean,
) {
    companion object {
        /** Use the server's review result; do not turn registration into an approval. */
        fun from(
            approval: String,
            status: String,
        ): CompanyReview =
            when {
                approval in listOf("رد شده", "عدم تأیید", "عدم تایید") -> CompanyReview("رد شده توسط شرکت", false, true)
                status == "لغو شد" || approval == "لغو شد" -> CompanyReview("لغو شده", false, true)
                approval == "در انتظار تأیید" || status == "در انتظار تأیید سفارش" ->
                    CompanyReview("در انتظار تأیید شرکت", false, false)
                approval == "تأیید شده" -> CompanyReview("تأیید شده توسط شرکت", true, false)
                status in listOf("ثبت شده", "در حال آماده سازی", "آماده ارسال", "ارسال شد", "تحویل شد") ->
                    CompanyReview("تأیید شده توسط شرکت", true, false)
                else -> CompanyReview("وضعیت تأیید در دسترس نیست", false, false)
            }
    }
}
