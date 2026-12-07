package ir.ghadirpartner.nativeapp

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

class ApiException(val status: Int, override val message: String) : Exception(message)

/** Records elapsed times for debug checkout requests without logging order or payment data. */
private class CheckoutRequestTiming : EventListener() {
    private val startedAt = android.os.SystemClock.elapsedRealtime()
    private var uploadStarted: Long? = null
    private var uploadFinished: Long? = null
    private var responseReceived: Long? = null

    override fun requestBodyStart(call: Call) {
        uploadStarted = android.os.SystemClock.elapsedRealtime()
    }

    override fun requestBodyEnd(call: Call, byteCount: Long) {
        uploadFinished = android.os.SystemClock.elapsedRealtime()
    }

    override fun responseHeadersEnd(call: Call, response: okhttp3.Response) {
        responseReceived = android.os.SystemClock.elapsedRealtime()
    }

    override fun callEnd(call: Call) = record("response")

    override fun callFailed(call: Call, ioe: IOException) = record("failure")

    private fun record(outcome: String) {
        val upload = uploadStarted?.let { start -> uploadFinished?.minus(start) }
        val wait = uploadFinished?.let { end -> responseReceived?.minus(end) }
        val total = android.os.SystemClock.elapsedRealtime() - startedAt
        android.util.Log.d("CheckoutTiming", "outcome=$outcome upload_ms=$upload wait_ms=$wait total_ms=$total")
    }
}

internal class PersistentCookieJar(context: Context) : CookieJar {
    private val prefs = context.getSharedPreferences("ghadir_native_cookies", Context.MODE_PRIVATE)
    private val secureStore=SecureSessionStore(context)
    private val key = "cookies_${BuildConfig.APP_MODE}"
    private val cache = mutableMapOf<String, Cookie>()

    init {
        val root = HttpUrl.Builder().scheme("https").host("ghadirpartner.ir").build()
        val legacy=prefs.getStringSet(key,null)?.toSet()
        val stored=legacy?:secureStore.load()
        if(legacy!=null) {
            secureStore.save(legacy)
            prefs.edit().remove(key).commit()
        }
        stored.forEach { raw ->
            Cookie.parse(root, raw)?.let { cache[it.name + "|" + it.path] = it }
        }
        cleanup()
    }

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if(url.scheme!="https"||url.host!="ghadirpartner.ir")return
        cookies.forEach { cookie -> cache[cookie.name + "|" + cookie.path] = cookie }
        cleanup()
        persist()
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        cleanup()
        if(url.scheme!="https"||url.host!="ghadirpartner.ir")return emptyList()
        return cache.values.filter { it.matches(url) }
    }

    @Synchronized
    fun clear() {
        cache.clear()
        secureStore.clear()
        prefs.edit().remove(key).commit()
    }

    private fun cleanup() {
        val now = System.currentTimeMillis()
        val expired = cache.filterValues { it.expiresAt < now }.keys
        expired.forEach(cache::remove)
    }

    private fun persist() {
        secureStore.save(cache.values.map {it.toString()}.toSet())
    }
}

class ApiClient(private val context: Context, internalClient: OkHttpClient? = null) {
    private val cookieJar = PersistentCookieJar(context.applicationContext)
    private val client = internalClient ?: OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .eventListenerFactory { call ->
            val request = call.request()
            if (BuildConfig.DEBUG && request.method == "POST" && request.url.encodedPath.endsWith("/api/orders/add")) {
                CheckoutRequestTiming()
            } else {
                EventListener.NONE
            }
        }
        .followRedirects(false).followSslRedirects(false)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    val isPortal: Boolean get() = BuildConfig.APP_MODE == "portal"
    val base: String get() = BuildConfig.API_BASE.trimEnd('/')

    private val memoryCache = ResponseCache(
        mapOf(
            "/api/catalog" to BuildConfig.CATALOG_CACHE_MS,
            "/api/offers" to BuildConfig.OFFERS_CACHE_MS,
            "/api/orders" to BuildConfig.ORDERS_CACHE_MS,
            "/api/me" to BuildConfig.PROFILE_CACHE_MS,
            "/api/addresses" to BuildConfig.ADDRESSES_CACHE_MS,
            "/api/reports/customer-summary" to BuildConfig.SUMMARY_CACHE_MS,
        ),
        CheckoutClock { android.os.SystemClock.elapsedRealtime() },
    )
    private fun clonePayload(text: String): Any = when {
        text.startsWith("{") -> JSONObject(text)
        text.startsWith("[") -> JSONArray(text)
        else -> text
    }
    /** Returns independent JSON objects and keeps parsing off the UI thread. */
    suspend fun get(path: String): Any = withContext(Dispatchers.IO) {
        clonePayload(memoryCache.read(path) { requestText("GET", path, null) })
    }

    /** Invalidates cached reads before and after every server mutation. */
    suspend fun post(path: String, body: JSONObject = JSONObject()): Any {
        memoryCache.clear()
        return try { request("POST", path, body) } finally { memoryCache.clear() }
    }

    private fun urlFor(path:String):HttpUrl {
        val url=(if(path.startsWith("http"))path else base+if(path.startsWith('/'))path else "/$path").toHttpUrl()
        require(url.scheme=="https"&&url.host=="ghadirpartner.ir"&&url.port==443&&url.username.isEmpty()&&url.password.isEmpty()) {"نشانی ارتباط مجاز نیست"}
        return url
    }

    private fun publicError(text: String, fallback: String, allowPlainText: Boolean = false): String {
        if (text.isBlank()) return fallback
        return try {
            val json = JSONObject(text)
            json.optString("message").ifBlank { json.optString("error") }.ifBlank { fallback }
        } catch (_: org.json.JSONException) {
            if (allowPlainText && text.length <= 320 && text.none { it.isISOControl() || it == '<' || it == '>' }) {
                text
            } else {
                fallback
            }
        }
    }

    /** Adapts transport text to the existing JSON API without exposing shared mutable objects. */
    suspend fun request(method: String, path: String, body: JSONObject?): Any = withContext(Dispatchers.IO) {
        clonePayload(requestText(method, path, body))
    }

    private fun requestText(method: String, path: String, body: JSONObject?): String {
        val builder = Request.Builder()
            .url(urlFor(path))
            .header("Accept", "application/json, text/plain;q=0.9")
            .header("User-Agent", "GhadirPartnerNative/${BuildConfig.VERSION_NAME} Android")
        if (method == "POST") {
            val payload = (body ?: JSONObject()).toString().toRequestBody("application/json; charset=utf-8".toMediaType())
            builder.post(payload)
        } else builder.get()

        if(BuildConfig.APP_MODE=="portal")builder.header("X-Ghadir-Offer-Product-Scope","multiple")
        return client.newCall(builder.build()).execute().use { response ->
            val text = response.body?.string().orEmpty().trim()
            if (!response.isSuccessful) {
                val plainError = response.code in 400..499 &&
                    response.header("Content-Type")?.substringBefore(';')?.trim().equals("text/plain", ignoreCase = true)
                throw ApiException(response.code, publicError(text, "خطای ارتباط با سرور (${response.code})", plainError))
            }
            text.ifBlank { "{}" }
        }
    }

    fun modeAllowed(me: JSONObject): Boolean {
        val roles = me.arr("roles").strings().toSet()
        return if (isPortal) {
            "customer" in roles
        } else {
            roles.any { it in setOf("admin", "sales", "finance", "prep", "viewer") }
        }
    }

    fun modeError(): String = if (isPortal) "این حساب برای پرتال مشتریان مجاز نیست." else "حساب مشتری اجازه ورود به اتوماسیون را ندارد."

    suspend fun login(identity: String, password: String): JSONObject {
        val body = JSONObject()
            .put("Username", identity.trim())
            .put("Password", password)
            .put("app_mode", BuildConfig.APP_MODE)
        post("/api/login", body)
        val session = me()
        if (!modeAllowed(session)) {
            logout()
            throw ApiException(403, modeError())
        }
        return session
    }

    suspend fun logout() {
        memoryCache.clear()
        try { get("/api/logout") } catch (_: Exception) {}
        cookieJar.clear()
        memoryCache.clear()
    }

    /** Check for a local session before attempting startup authentication. */
    internal fun hasSession(): Boolean = cookieJar.loadForRequest(urlFor("/api/me")).isNotEmpty()

    suspend fun me(): JSONObject = get("/api/me") as JSONObject

    suspend fun downloadFile(path: String, fileName: String, mimeType: String): String = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(urlFor(path))
            .header("Accept", mimeType)
            .header("User-Agent", "GhadirPartnerNative/${BuildConfig.VERSION_NAME} Android")
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                val text = response.body?.string().orEmpty()
                throw ApiException(response.code, publicError(text, "دانلود فایل ناموفق بود (${response.code})"))
            }
            val body = response.body ?: throw ApiException(500, "فایل دریافتی خالی است")
            val safeName = fileName.replace(Regex("[^A-Za-z0-9._-]"), "-")
            saveDownload(safeName, mimeType) { output -> body.byteStream().use { it.copyTo(output) } }
        }
    }

    private fun saveDownload(fileName: String, mimeType: String, write: (java.io.OutputStream) -> Unit): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
            if (!dir.exists()) dir.mkdirs()
            return File(dir, fileName).also { file -> file.outputStream().use(write) }.absolutePath
        }
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, mimeType)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/GhadirPartner")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw ApiException(500, "امکان ایجاد فایل دانلود وجود ندارد")
        try {
            resolver.openOutputStream(uri)?.use(write)
                ?: throw ApiException(500, "امکان ذخیره فایل وجود ندارد")
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } catch (failure: Exception) {
            resolver.delete(uri, null, null)
            throw failure
        }
        return "Downloads/GhadirPartner/$fileName"
    }

    /** Export the selected delivered order and model as an Excel workbook. */
    suspend fun saveSerialsExcel(order: JSONObject, model: String = ""): String = withContext(Dispatchers.IO) {
        val rows = serialExportRows(order, model)
        saveDownload(serialFileName(order, "xlsx"), SerialWorkbook.mimeType) { output ->
            SerialWorkbook.write(output, order.s("number"), rows)
        }
    }

    private fun serialFileName(order: JSONObject, extension: String): String {
        val number = order.s("number").replace(Regex("[^A-Za-z0-9_-]"), "-")
        return "serials-${number.ifBlank { order.i("id").toString() }}.$extension"
    }

    private fun serialExportRows(order: JSONObject, model: String): List<OrderSerialRow> {
        require(order.s("status") == "تحویل شد") { "دریافت سریال‌ها فقط برای سفارش تحویل‌شده امکان‌پذیر است" }
        return orderSerialRows(order, model).ifEmpty { throw ApiException(404, "برای این مدل هنوز سریالی ثبت نشده است") }
    }

    suspend fun saveSerialsPdf(order: JSONObject, model: String = ""): String = withContext(Dispatchers.IO) {
        val rows = serialExportRows(order, model)
        val doc = PdfDocument()
        try {
            val pageWidth = 595
            val pageHeight = 842
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.rgb(16, 42, 67)
                textAlign = Paint.Align.RIGHT
                typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
            }
            fun drawText(canvas: android.graphics.Canvas, text: String, x: Float, y: Float, size: Float = 11f, bold: Boolean = false) {
                paint.textSize = size
                paint.typeface = android.graphics.Typeface.create("sans-serif", if (bold) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                canvas.drawText(text, x, y, paint)
            }

            val perPage = 24
            val pages = (rows.size + perPage - 1) / perPage
            for (pageIndex in 0 until pages) {
                val page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageIndex + 1).create())
                val canvas = page.canvas
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 1.5f
                canvas.drawRoundRect(28f, 28f, 567f, 814f, 12f, 12f, paint)
                paint.style = Paint.Style.FILL

                drawText(canvas, "لیست سریال‌های مشتری", 540f, 62f, 20f, true)
                drawText(canvas, "شماره سفارش: ${order.optString("number")}", 540f, 90f, 12f, true)
                val customer = order.optString("customer_name")
                if (customer.isNotBlank()) drawText(canvas, "مشتری: $customer", 540f, 112f, 11f)
                drawText(canvas, "تاریخ: ${formatDateFa(order.optString("created_at"))}", 540f, 134f, 11f)
                drawText(canvas, "صفحه ${pageIndex + 1} از $pages", 540f, 156f, 10f)

                var y = 194f
                drawText(canvas, "ردیف", 540f, y, 11f, true)
                drawText(canvas, "مدل دستگاه", 455f, y, 11f, true)
                drawText(canvas, "سریال", 205f, y, 11f, true)
                y += 14f
                paint.color = android.graphics.Color.rgb(220, 227, 235)
                canvas.drawLine(45f, y, 545f, y, paint)
                paint.color = android.graphics.Color.rgb(16, 42, 67)
                y += 22f

                val from = pageIndex * perPage
                val to = minOf(rows.size, from + perPage)
                for (idx in from until to) {
                    val (product, serial) = rows[idx]
                    drawText(canvas, (idx + 1).toString(), 540f, y, 10f)
                    drawText(canvas, shortProductName(product).take(28), 455f, y, 10f)
                    paint.textAlign = Paint.Align.LEFT
                    drawText(canvas, serial, 55f, y, 10f, true)
                    paint.textAlign = Paint.Align.RIGHT
                    y += 25f
                    paint.color = android.graphics.Color.rgb(235, 239, 244)
                    canvas.drawLine(45f, y - 12f, 545f, y - 12f, paint)
                    paint.color = android.graphics.Color.rgb(16, 42, 67)
                }
                drawText(canvas, "قدیر پارتنر • پشتیبانی 09981638272", 540f, 790f, 9f)
                doc.finishPage(page)
            }

            saveDownload(serialFileName(order, "pdf"), "application/pdf") { doc.writeTo(it) }
        } finally {
            doc.close()
        }
    }

    suspend fun saveProformaPdf(order: JSONObject, invoice: Boolean = false): String = withContext(Dispatchers.IO) {
        val doc = PdfDocument()
        try {
            val profile = me().optJSONObject("customer") ?: JSONObject()
            OfficialInvoice.render(doc, order, profile, context, invoice)

            val safe = order.optString("number").replace(Regex("[^A-Za-z0-9_-]"), "-")
            val fileName = "${if(invoice) "invoice" else "proforma"}-${safe.ifBlank { order.optInt("id").toString() }}.pdf"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/GhadirPartner")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw ApiException(500, "امکان ایجاد فایل پیش‌فاکتور وجود ندارد")
                try {
                    resolver.openOutputStream(uri)?.use { doc.writeTo(it) }
                        ?: throw ApiException(500, "امکان ذخیره PDF وجود ندارد")
                    values.clear(); values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    "Downloads/GhadirPartner/$fileName"
                } catch (e: Exception) {
                    resolver.delete(uri, null, null); throw e
                }
            } else {
                val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
                if (!dir.exists()) dir.mkdirs()
                val file = File(dir, fileName)
                file.outputStream().use { doc.writeTo(it) }
                file.absolutePath
            }
        } finally {
            doc.close()
        }
    }

}
