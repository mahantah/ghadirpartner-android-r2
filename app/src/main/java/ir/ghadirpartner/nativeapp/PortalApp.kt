package ir.ghadirpartner.nativeapp

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import android.widget.Toast
import android.net.Uri
import android.graphics.BitmapFactory
import androidx.compose.animation.Crossfade
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.io.InputStream
import org.json.JSONArray
import org.json.JSONObject

private val portalNav = listOf(
    NavItem("home", "پیشخوان", Icons.Default.Home),
    NavItem("catalog", "لیست قیمت", Icons.Default.Payments),
    NavItem("new", "ثبت سفارش", Icons.Default.ShoppingCart),
    NavItem("orders", "سفارشات من", Icons.AutoMirrored.Filled.ReceiptLong)
)

@Composable
fun PortalApp(api: ApiClient, me: JSONObject, onLogout: () -> Unit) {
    key(me.s("username")) { PortalAccountApp(api,me,onLogout) }
}

@Composable
private fun PortalAccountApp(api: ApiClient, me: JSONObject, onLogout: () -> Unit) {
    val context = LocalContext.current
    val inbox = remember(api, me.s("username")) { PortalInboxState(api,context,me.s("username")) }
    val inboxOrders = remember(api) { OrderCheckoutService(OrderRepository(api)) }
    val appScope = rememberCoroutineScope()
    val screenStates = rememberSaveableStateHolder()
    var catalogOrigin by rememberSaveable { mutableStateOf("home") }
    var orderOrigin by rememberSaveable { mutableStateOf("orders") }
    var offersOrigin by rememberSaveable { mutableStateOf("home") }
    var serialDetailOrigin by rememberSaveable { mutableStateOf("order-detail") }
    var serialsOrigin by rememberSaveable { mutableStateOf("orders") }
    var ordersFromProfile by rememberSaveable { mutableStateOf(false) }
    var catalogProduct by rememberSaveable { mutableStateOf("") }
    var catalogGroup by rememberSaveable { mutableStateOf("serial") }
    var selectedOffer by rememberSaveable { mutableStateOf<Int?>(null) }
    var offerCode by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(inbox) {
        (context as FragmentActivity).lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while(true) { inbox.refresh(); delay(60000) }
        }
    }
    val photoKey = "photo_uri:" + me.s("username")
    val profilePrefs = remember { context.getSharedPreferences("ghadir_profile", android.content.Context.MODE_PRIVATE) }
    var profilePhotoUri by remember { mutableStateOf(profilePrefs.getString(photoKey, "") ?: "") }
    var screen by rememberSaveable { mutableStateOf("home") }
    var selectedOrder by rememberSaveable(stateSaver = NullableJsonSaver) { mutableStateOf<JSONObject?>(null) }
    var inboxOrigin by rememberSaveable { mutableStateOf("home") }
    var proformaOrigin by rememberSaveable {mutableStateOf("documents")}
    var currentMe by rememberSaveable(stateSaver=JsonSaver) { mutableStateOf(JSONObject(me.toString())) }
    LaunchedEffect(api, me.s("username")) {
        try {
            val access = PortalAccountService(api).accessLevel()
            if (access.isNotBlank()) currentMe = JSONObject(currentMe.toString()).put("portal_access_level", access)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Existing servers have no access-level endpoint.
        }
    }
    val access = currentMe.s("portal_access_level")
    val canOrder = access !in setOf("viewer", "finance")
    val visiblePortalNav = if (canOrder) portalNav else portalNav.filterNot { it.key == "new" }
    val customerName = currentMe.obj("customer").s("name").ifBlank { currentMe.s("username") }

    var checkoutBusy by remember {mutableStateOf(false)}
    var profileBusy by remember {mutableStateOf(false)}
    var checkoutDraftSnapshot by remember {mutableStateOf<JSONObject?>(null)}
    var checkoutSessionKey by rememberSaveable {mutableIntStateOf(0)}
    var restoreCheckoutDraft by remember {mutableStateOf<JSONObject?>(null)}
    val abandonedStore = remember(me.s("username")) {
        AbandonedOrderService(
            AbandonedOrderRepository(context, me.s("username")),
            DailyDraftPolicy(CheckoutClock { System.currentTimeMillis() }, java.util.TimeZone.getTimeZone(BuildConfig.CHECKOUT_TIME_ZONE)),
        )
    }
    var abandonedRevision by remember {mutableIntStateOf(0)}
    LaunchedEffect(abandonedStore) {
        (context as FragmentActivity).lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                abandonedRevision++
                delay(abandonedStore.millisUntilMidnight())
            }
        }
    }
    val abandonedOrder=remember(abandonedRevision) {abandonedStore.load()}
    val activity = remember(api) { PortalActivityReporter(api) }
    var activityCart by remember { mutableStateOf(abandonedOrder?.let(::cartFromDraft)) }
    LaunchedEffect(activity) {
        (context as FragmentActivity).lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) delay(activity.report())
        }
    }
    LaunchedEffect(activity, activityCart) {
        val lines = activityCart ?: return@LaunchedEffect
        delay(500)
        activity.report(lines)
    }
    fun parkActiveCheckout() {
        val snapshot=checkoutDraftSnapshot ?: abandonedStore.load()
        if(snapshot!=null&&snapshot.optJSONArray("cart")?.length()?:0>0) {
            abandonedStore.save(snapshot)
            abandonedRevision++
        }
        checkoutDraftSnapshot=null
        checkoutSessionKey++
    }
    fun clearAbandonedDraft() {
        abandonedStore.clear()
        abandonedRevision++
        restoreCheckoutDraft=null
    }
    var checkoutTitle by remember {mutableStateOf("ثبت سفارش")}
    var checkoutBackRequest by rememberSaveable {mutableIntStateOf(0)}
    var accountSection by rememberSaveable { mutableStateOf("profile") }
    var profileTitle by remember {mutableStateOf("حساب کاربری")}
    var profileBackRequest by rememberSaveable {mutableIntStateOf(0)}
    var cancelView by remember {mutableStateOf(false)}
    var orderBackRequest by remember {mutableIntStateOf(0)}
    var documentOrigin by rememberSaveable { mutableStateOf("orders") }
    fun goBack() {
        if(checkoutBusy||profileBusy)return
        when (screen) {
            "revision" -> {
                val termsLocked = selectedOrder?.obj("customer_correction")?.has("settlement_amounts") == true
                if (checkoutTitle == "ثبت سفارش" || (termsLocked && checkoutTitle == "نحوه تسویه")) screen="order-detail"
                else checkoutBackRequest++
            }
            "new" -> if (checkoutTitle != "ثبت سفارش") checkoutBackRequest++ else {parkActiveCheckout();screen="home"}
            "profile","settings","contact","wallet" -> if (accountSection != screen) profileBackRequest++ else screen="home"
            "inbox" -> screen=inboxOrigin
            "catalog" -> screen=catalogOrigin
            "order-detail" -> if(cancelView) orderBackRequest++ else screen=orderOrigin
            "serial-detail" -> screen=serialDetailOrigin
            "serials" -> screen=serialsOrigin
            "orders" -> screen=if(ordersFromProfile) "profile" else "home"
            "proforma","invoice" -> screen=proformaOrigin
            "documents" -> screen=documentOrigin
            "addresses", "summary" -> screen="profile"
            "offers" -> if(selectedOffer!=null) selectedOffer=null else screen=offersOrigin
            "success" -> screen="orders"
            else -> screen="home"
        }
    }
    var lastHomeBack by remember(screen) { mutableLongStateOf(-3000L) }
    BackHandler(enabled = screen == "home") {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastHomeBack < 2000L) context.fragmentActivity()?.finish()
        else {
            lastHomeBack = now
            Toast.makeText(context, "برای خروج دوباره بازگشت را بزنید", Toast.LENGTH_SHORT).show()
        }
    }
    BackHandler(enabled = screen != "home") { goBack() }
    fun navigate(destination: String) {
        if (destination == "new" && !canOrder) return
        if (destination == "catalog" && screen != destination) catalogOrigin = screen
        if(destination=="documents") documentOrigin=screen
        if(destination=="serials") serialsOrigin=screen
        screen = destination
    }
    fun selectTab(destination:String) {
        if(checkoutBusy||profileBusy)return
        if(screen=="new"&&destination!="new")parkActiveCheckout()
        if(destination=="orders") ordersFromProfile=false
        selectedOffer=null; navigate(destination)
    }
    val baseScreen = when (screen) {
        "order-detail" -> orderOrigin
        else -> screen
    }
    val navScreen=when(screen){"serials","serial-detail","order-detail","success","revision"->"orders";"documents","invoice"->"orders";"proforma","addresses","summary"->"profile";"inbox","offers"->"home";else->screen}
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    LaunchedEffect(menuOpen) { if(menuOpen) drawer.open() else drawer.close() }
    val keyboardVisible=WindowInsets.ime.getBottom(LocalDensity.current)>0
    val direction=LocalLayoutDirection.current
    val titles = mapOf("documents" to "فاکتورهای من", "invoice" to "فاکتور سفارش", "proforma" to "پیش‌فاکتور", "success" to "سفارش ثبت شد", "serials" to "سریال‌های من", "addresses" to "آدرس‌های من", "home" to "پیشخوان", "catalog" to "قیمت و موجودی", "new" to "ثبت سفارش", "orders" to "سفارش‌های من", "profile" to "پروفایل", "order-detail" to "جزئیات سفارش", "inbox" to "مرکز پیام", "offers" to "طرح‌ها و آفرها")
    ModalNavigationDrawer(drawerState=drawer, gesturesEnabled=false, drawerContent={
        ModalDrawerSheet(Modifier.widthIn(max=340.dp), drawerContainerColor=AppBackground, drawerShape=RoundedCornerShape(topEnd=36.dp,bottomEnd=36.dp)) {
            Row(Modifier.fillMaxWidth().padding(top=20.dp, start=12.dp, end=12.dp),horizontalArrangement=Arrangement.End) {
                NeoThemeSwitch { AppAppearance.toggle(context) }
                NotificationBell(inbox.unread, {menuOpen=false;inboxOrigin=screen;selectTab("inbox");appScope.launch {inbox.refresh()}},Modifier.size(36.dp))
                IconButton(onClick={menuOpen=false}) {Icon(Icons.Default.Close,"بستن منو")}
            }
            NeoDrawerIdentity(customerName, if(access.isBlank()||access=="manager") "مدیر نمایندگی" else DelegateAccess.label(access))
            listOf("profile" to "حساب کاربری","settings" to "تنظیمات","contact" to "تماس با ما").forEach { (entry,label) ->
                ProfileShortcut(label, when(entry) {"settings" -> Icons.Default.Settings; "contact" -> Icons.Default.HeadsetMic; else -> Icons.Default.PersonOutline}, Orange, Modifier.fillMaxWidth().padding(horizontal=10.dp, vertical=4.dp),compact=true) { menuOpen=false;accountSection=entry;selectTab(entry) }
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick={menuOpen=false;java.io.File(context.cacheDir,"checkout-state").deleteRecursively();onLogout()}, modifier=Modifier.padding(horizontal=16.dp).size(44.dp)) { Icon(Icons.AutoMirrored.Filled.Logout,"خروج از حساب", Modifier.size(24.dp), tint=Danger) }
            Text("نسخه "+BuildConfig.VERSION_NAME,Modifier.padding(16.dp))
        }
    }) {
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
        if (AppAppearance.dark) listOf(Color(0xFF121D33), Color(0xFF172B43))
        else listOf(AppBackground, ApprovedPalette.background)
    ))) { Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            val backScreen=baseScreen in setOf("profile","settings","contact","wallet","inbox","documents","invoice","proforma","success","addresses","serials","serial-detail","revision") || (baseScreen=="orders"&&ordersFromProfile) || (baseScreen=="offers"&&selectedOffer!=null) || (baseScreen=="new"&&checkoutTitle!="ثبت سفارش")
            val title=if(baseScreen=="serial-detail")"سریال دستگاه‌ها" else if(baseScreen in setOf("profile","settings","contact","wallet"))profileTitle else if(baseScreen=="revision"&&checkoutTitle=="ثبت سفارش")"اصلاح سفارش" else if(baseScreen in setOf("new","revision"))checkoutTitle else if(baseScreen=="offers"&&selectedOffer!=null)"جزئیات آفر" else titles[baseScreen]?:"قدیر پارتنر"
            if(backScreen) PortalBackHeader(if(title=="نحوه تسویه") "تسویه حساب" else title) {
                goBack()
            } else PortalGlassHeader(title.takeUnless { baseScreen == "home" }) { if (!checkoutBusy && !profileBusy) menuOpen = true }
        },
        bottomBar = {
            if(!keyboardVisible)FigmaBottomBar(visiblePortalNav,navScreen,::selectTab,modifier=Modifier.background(if (AppAppearance.dark) Color(0xFF172B43) else ApprovedPalette.background).navigationBarsPadding())
        }
    ) { pad ->
        val bodyPadding=PaddingValues(start=pad.calculateStartPadding(direction),top=pad.calculateTopPadding(),end=pad.calculateEndPadding(direction),bottom=pad.calculateBottomPadding())
        Row(Modifier.fillMaxSize().padding(bodyPadding).consumeWindowInsets(bodyPadding).imePadding()) {

            Box(Modifier.weight(1f).fillMaxHeight(),contentAlignment=Alignment.TopCenter) {
            Box(Modifier.widthIn(max=840.dp).fillMaxSize()) {
            Crossfade(targetState = baseScreen, label = "portal-nav") { target ->
                screenStates.SaveableStateProvider(me.s("username") + ":" + target + if(target=="new")":$checkoutSessionKey" else "") {
                when (target) {
                    "home" -> PortalHome(
                        api,
                        navigate = { selectedOffer=null; if(it=="wallet"){accountSection="wallet";screen="wallet"} else { if(it=="serials")serialsOrigin="home";if(it=="offers")offersOrigin="home";navigate(it) } },
                        customerName = customerName, accountKey=me.s("username"),
                        openOrder = { orderOrigin=screen; selectedOrder = it; screen = "order-detail" },
                        openOffer = {offersOrigin=screen;selectedOffer=it;screen="offers"}
                    )
                    "orders" -> PortalOrders(api,abandonedOrder=abandonedOrder,onContinueAbandoned={
                        restoreCheckoutDraft=it;checkoutSessionKey++;screen="new"
                    },onDeleteAbandoned={clearAbandonedDraft();activityCart=emptyList()},onNavigate=::navigate) { orderOrigin=screen; selectedOrder = it; screen = "order-detail" }
                    "catalog" -> PortalCatalog(api, onBack = ::goBack) { product, group ->
                        catalogProduct = product
                        catalogGroup = group
                        screen = "new"
                    }
                    "new" -> if (!canOrder) DesignNotice("ثبت سفارش در سطح دسترسی شما مجاز نیست.") else PortalNewOrder(api, offerCode, catalogProduct, catalogGroup, restoreDraft=restoreCheckoutDraft,abandonedBanner=abandonedOrder,
                        onProductConsumed={catalogProduct=""},onBusyChanged={checkoutBusy=it},
                        onDraftSnapshot={snapshot->
                            if (snapshot != null || checkoutDraftSnapshot != null) {
                                activityCart = snapshot?.let(::cartFromDraft).orEmpty()
                            }
                            checkoutDraftSnapshot=snapshot
                            // Persist during edits so immediate navigation cannot discard the last cart.
                            if(snapshot!=null)abandonedStore.save(snapshot)
                        },onClearAbandoned={clearAbandonedDraft()},onRestoreConsumed={restoreCheckoutDraft=null},
                        onStageChanged={checkoutTitle=it},backRequest=checkoutBackRequest) { createdOrder ->
                        offerCode=""
                        clearAbandonedDraft()
                        activityCart=emptyList()
                        orderOrigin="orders"
                        selectedOrder = createdOrder
                        screen = "success"
                    }
                    "serials" -> PortalOrders(api, deliveredOnly=true,onNavigate=::navigate) {serialDetailOrigin=screen;selectedOrder=it;screen="serial-detail"}
                    "documents" -> PortalDocuments(api,currentMe,selected=null,onOpen={ selectedOrder=it;proformaOrigin="documents";screen="invoice" },invoiceMode=true)
                    "invoice" -> PortalDocuments(api,currentMe,selectedOrder,onOpen={},invoiceMode=true)
                    "proforma" -> PortalDocuments(api,currentMe,selectedOrder,onOpen={})
                    "success" -> selectedOrder?.let {order->
                        Column(Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(16.dp)) {
                            DesignState("سفارش با موفقیت ثبت شد","از بخش سفارش‌ها مراحل آماده‌سازی و ارسال را پیگیری کنید.",R.drawable.design_success,success=true)
                            GlassSurface {Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                                DetailLine("کد پیگیری",faDigits(order.s("number")))
                                DetailLine("اقلام",orderItemsDescription(order))
                            }}
                            DesignNotice("سفارش برای بررسی شرکت ثبت شد. نتیجهٔ تأیید یا عدم تأیید را در مراحل سفارش می‌بینید.")
                            GhadirButton("مشاهده سفارش",{screen="order-detail"})
                            GhadirButton("دریافت پیش‌فاکتور",{proformaOrigin="success";screen="proforma"},secondary=true)
                        }
                    }
                    "addresses" -> PortalAddresses(api)
                    "summary" -> PortalHome(api,customerName,::navigate,{orderOrigin=screen;selectedOrder=it;screen="order-detail"},showReport=true)
                    "offers" -> PortalOffers(api, selectedOffer,onOpen={selectedOffer=it}) { code -> offerCode=code; screen="new" }
                    "inbox" -> PortalInbox(inbox, onOrder={ id ->
                        appScope.launch {
                            try {
                                selectedOrder = inboxOrders.find(id)
                                orderOrigin = "inbox"
                                screen = "order-detail"
                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                throw cancelled
                            } catch(e: Exception){Toast.makeText(context,"دریافت سفارش ناموفق بود؛ دوباره تلاش کنید",Toast.LENGTH_LONG).show()}
                        }
                    }, onOffer={ id -> offersOrigin="inbox";selectedOffer=id;screen="offers" })
                    "revision" -> selectedOrder?.let { order ->
                        val version = order.obj("customer_correction").i("version")
                        val revisionDraft = remember(order.i("id"), version) { draftFromReturnedOrder(order) }
                        key(order.i("id"), version) {
                            PortalNewOrder(
                                api, restoreDraft = revisionDraft, revisionOrder = order,
                                onBusyChanged = { checkoutBusy = it }, onStageChanged = { checkoutTitle = it },
                                backRequest = checkoutBackRequest,
                            ) { updated ->
                                selectedOrder = updated
                                screen = "order-detail"
                            }
                        }
                    }
                    "serial-detail" -> selectedOrder?.let {order->PortalSerials(api,order){screen=serialDetailOrigin}}
                    "profile","settings","contact","wallet" -> PortalProfile(
                        api = api,
                        me = currentMe,
                        onUpdated = { result ->
                            val next = JSONObject(currentMe.toString())
                            next.put("customer", result.obj("customer"))
                            next.put("alternate_mobile", result.s("alternate_mobile"))
                            currentMe = next
                        },
                        onPhotoUpdated = { profilePhotoUri = it },
                        onLogout = {
                            runCatching {java.io.File(context.cacheDir,"checkout-state").deleteRecursively()}
                            onLogout()
                        },
                        onProforma = { navigate("documents") }, onNavigate = {
                            if(it=="orders") ordersFromProfile=true
                            if(it=="serials") serialsOrigin="profile"
                            if(it=="offers") offersOrigin="profile"
                            if(it=="inbox") inboxOrigin="profile"
                            screen=it
                        },
                        entry=target,view=accountSection,onViewChanged={accountSection=it},onSectionChanged={profileTitle=it},onBusyChanged={profileBusy=it},backRequest=profileBackRequest
                    )
                    else -> Unit
                }
                }
            }
            }
            }
        }
    } } }

    if (screen == "order-detail") {
        selectedOrder?.let { order ->
            PortalPageDialog(if (cancelView) "لغو سفارش" else "جزئیات سفارش", ::goBack) {
                PortalOrderDetails(api, order, onBack = { screen = orderOrigin }, onAmendmentResolved={ ordersFromProfile=false;screen="orders" },
                    onProforma = { navigate("documents") }, me = currentMe,
                    onSerials = { serialDetailOrigin = "order-detail"; screen = "serial-detail" },
                    onRevise = { selectedOrder = it; checkoutTitle = "ثبت سفارش"; screen = "revision" },
                    onOrderUpdated = { selectedOrder = it }, onSectionChanged = { cancelView = it },
                    backRequest = orderBackRequest)
            }
        }
    }
}

private fun promoNorm(v: String): String = v.replace(Regex("\\s+"), "").trim().uppercase()

internal fun offerDiscountTextNative(o: JSONObject): String {
    val type = o.s("discount_type")
    val value = o.l("discount_value")
    return when {
        type == "percent" && value > 0 -> "${faNumber(value)}٪ تخفیف"
        type == "amount" && value > 0 -> "${formatMoney(value)} تومان تخفیف"
        else -> "پیشنهاد ویژه"
    }
}

@Composable
private fun PortalHome(api: ApiClient, customerName: String, navigate: (String) -> Unit, openOrder: (JSONObject) -> Unit, openOffer:(Int)->Unit={}, showReport:Boolean=false, accountKey:String="") {
    val scope = rememberCoroutineScope()
    val intake = rememberOrderIntake(api)
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var orders by remember { mutableStateOf(emptyList<JSONObject>()) }
    var ordersLoaded by remember { mutableStateOf(false) }
    var offers by remember { mutableStateOf(emptyList<JSONObject>()) }
    var stats by remember { mutableStateOf(JSONObject()) }
    var loadedAccount by remember {mutableStateOf(false)}
    val popupContext=LocalContext.current
    val popupService=remember(accountKey) {OfferPopupService(OfferPopupRepository(popupContext.getSharedPreferences("offer-popup",0),accountKey),OfferPopupPolicy())}
    var popup by rememberSaveable(accountKey,stateSaver=NullableJsonSaver) {mutableStateOf<JSONObject?>(null)}
    LaunchedEffect(offers) {
        if(BuildConfig.OFFER_POPUP_ENABLED&&!showReport&&accountKey.isNotBlank())popup=popupService.next(offers)
    }


    fun refresh() {
        scope.launch {
            loading = true; error = ""
            try {
                coroutineScope {
                    val ordersReq = async {
                        (api.get("/api/orders") as JSONArray).objects().sortedByDescending { it.i("id") }.also {
                            orders = it
                            ordersLoaded = true
                        }
                    }
                    launch {
                        try {
                            offers = (api.get("/api/offers") as JSONArray).objects().filterNot { it.b("used_by_customer") }
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // Offers have their own page and may be retried independently.
                        }
                    }
                    val statsReq = async {
                        try { api.get("/api/reports/customer-summary") as? JSONObject ?: JSONObject() }
                        catch(e: kotlinx.coroutines.CancellationException) { throw e }
                        catch(_: Exception) { JSONObject() }
                    }
                    val purchasedReq = if (showReport) async {
                        try { (api.get("/api/purchased-devices") as JSONObject).i("qty") }
                        catch(e: kotlinx.coroutines.CancellationException) { throw e }
                        catch(_: Exception) { null }
                    } else null

                    val loadedOrders = ordersReq.await()
                    val loadedStats = statsReq.await().takeIf { it.length() > 0 }
                        ?: customerSummaryFromOrders(loadedOrders)
                    stats = loadedStats
                    loadedAccount = true
                    if (purchasedReq != null) {
                        val purchased = purchasedReq.await() ?: run {
                            val serialModels = (api.get("/api/catalog") as JSONArray).objects()
                                .filter { it.b("serial_required") }.map { it.s("name") }.toSet()
                            loadedOrders.filter { it.s("status") == "تحویل شد" }.sumOf { order ->
                                order.arr("items").objects()
                                    .filter { it.s("product") in serialModels }.sumOf { it.i("qty") }
                            }
                        }
                        stats = JSONObject(loadedStats.toString()).put("purchased_device_qty", purchased)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {throw e}
            catch (e: Exception) { error = e.message ?: "خطا در دریافت اطلاعات" }
            loading = false
        }
    }
    LaunchedEffect(Unit) { refresh() }
    if (loading && !ordersLoaded) { PartnerLoginLoader(); return }
    if(showReport && error.isNotBlank()&&!loadedAccount) {
        Column(Modifier.fillMaxSize().padding(horizontal=20.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
            DesignState("اطلاعات حساب دریافت نشد","ارتباط با سرویس برقرار نشد. اتصال را بررسی کنید و دوباره تلاش کنید.",R.drawable.design_offline)
            GhadirButton("تلاش دوباره",{refresh()})
        }
        return
    }

    popup?.let { offer ->
        fun dismissOffer() {popupService.acknowledge(offer);popup=null}
        AlertDialog(onDismissRequest={dismissOffer()},icon={Icon(Icons.Default.LocalOffer,null,tint=Orange)},
            title={Text(offer.s("title"),textAlign=TextAlign.Center,modifier=Modifier.fillMaxWidth())},
            text={Column(Modifier.heightIn(max=320.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Text(offer.s("description").ifBlank {"شرایط این طرح ویژه را ببینید."},color=Ink,textAlign=TextAlign.Center,modifier=Modifier.fillMaxWidth())
                Text(offerDiscountTextNative(offer),color=Orange,textAlign=TextAlign.Center,modifier=Modifier.fillMaxWidth())
            }},confirmButton={TextButton(onClick={dismissOffer();openOffer(offer.i("id"))}){Text("مشاهده طرح")}},
            dismissButton={TextButton(onClick={dismissOffer()}){Text("فعلاً بستن")}},containerColor=AppSurface)
    }

    if(showReport) {
        LazyColumn(Modifier.fillMaxSize().padding(horizontal=20.dp),contentPadding=PaddingValues(top=12.dp,bottom=28.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
            if(error.isNotBlank())item {ErrorBanner(error){error=""};GhadirButton("تلاش دوباره",{refresh()})}
            item {PurchaseTrendCard(orders)}
            item {StatTile("کل دستگاه‌های خریداری‌شده",faNumber(stats.i("purchased_device_qty")),"سفارش‌های تحویل‌شده",Modifier.fillMaxWidth())}
            item {Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                StatTile("۷ روز",faNumber(stats.obj("week").i("orders")),"سفارش",Modifier.weight(1f))
                StatTile("۳۰ روز",faNumber(stats.obj("month").i("orders")),"سفارش",Modifier.weight(1f))
                StatTile("۹۰ روز",faNumber(stats.obj("three_months").i("orders")),"سفارش",Modifier.weight(1f))
            }}
        }
        return
    }
    var bannerIndex by remember(offers) { mutableIntStateOf(0) }
    LaunchedEffect(offers) {
        while (offers.size > 1) { delay(5000); bannerIndex = (bannerIndex + 1) % offers.size }
    }
    val featured = offers.getOrNull(bannerIndex)
    var balance by remember(api) { mutableStateOf<Long?>(null) }
    LaunchedEffect(api) {
        try { balance = (api.get("/api/native/credit") as JSONObject).optJSONObject("wallet")?.optLong("balance") }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { balance = null }
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal=20.dp),contentPadding=PaddingValues(top=12.dp,bottom=28.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
        if(error.isNotBlank())item {
            if (!ordersLoaded) DesignState("اطلاعات حساب دریافت نشد","ارتباط با سرویس برقرار نشد. اتصال را بررسی کنید و دوباره تلاش کنید.",R.drawable.design_offline)
            else ErrorBanner(error){error=""}
            GhadirButton("تلاش دوباره",{refresh()})
        }
        if(!intake.enabled) item {OrderIntakeNotice(intake)}
        item { Column(verticalArrangement=Arrangement.spacedBy(2.dp)) {
            Text("سلام، $customerName",color=Ink,fontSize=22.sp,lineHeight=36.sp,fontWeight=FontWeight.Bold)
            Text("خلاصه حساب شما",color=Muted,fontSize=14.sp,lineHeight=23.sp)
        }}
        item { Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            NeoDashboardTile("کیف پول",Icons.Default.AccountBalanceWallet,Orange,Modifier.weight(1f).height(76.dp),balance?.let { formatMoney(it)+" تومان" } ?: "مشاهده کیف پول") {navigate("wallet")}
            NeoDashboardTile("طرح‌های من",Icons.Default.LocalOffer,ApprovedPalette.complement,Modifier.weight(1f).height(76.dp)) {navigate("offers")}
        } }
        item {DesignOfferHero(featured?.s("title")?:"طرح‌ها و آفرهای قدیر پارتنر",
            featured?.s("description")?.ifBlank {"شرایط و مدل‌های مشمول را ببینید."}
                ?:"پیشنهادهای مجاز حساب شما در بخش آفرها نمایش داده می‌شوند.",
            "مشاهده آفر") {if(featured!=null)openOffer(featured.i("id")) else navigate("offers")}}
        item { Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            NeoDashboardTile("سریال‌های من",Icons.Default.QrCode2,Orange,Modifier.weight(1f).height(76.dp)) {navigate("serials")}
            NeoDashboardTile("فاکتورهای من",Icons.AutoMirrored.Filled.ReceiptLong,Orange,Modifier.weight(1f).height(76.dp)) {navigate("documents")}
        } }
        if (ordersLoaded) {
            if (orders.isEmpty()) item {
                DesignState("هنوز سفارشی ندارید","پس از ثبت اولین سفارش، وضعیت و جزئیات آن را اینجا می‌بینید.",R.drawable.design_empty_orders)
            } else item { DesignOrderCard(orders.first(), latest = true) { openOrder(orders.first()) } }
        }
    }
}
@Composable
private fun PortalSummaryHero(amount: Long, orders: Int, qty: Int) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), color = Navy) {
        Row(Modifier.background(PortalBrandBrush).padding(16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("خلاصه حساب شما", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text("خرید این ماه: ${formatMoney(amount)} تومان", color = Color(0xFFFFC574), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text("${faNumber(orders)} سفارش · ${faNumber(qty)} دستگاه", color = Color.White, fontSize = 12.sp)
            }
            PaymentArtwork(R.drawable.payment_ref_hero, Modifier.size(82.dp, 64.dp))
        }
    }
}

@Composable
private fun MiniAction(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    GlassCard(elevation = CardDefaults.cardElevation(defaultElevation = 5.dp), modifier = modifier.clickable(onClick = onClick), colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(24.dp)) {
        Column(Modifier.fillMaxWidth().padding(vertical = 15.dp, horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(42.dp).clip(CircleShape).background(Color(0xFFFFE7D5)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = Orange, modifier = Modifier.size(23.dp))
            }
            Spacer(Modifier.height(7.dp))
            Text(title, color = NavyDeep, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2)
        }
    }
}

@Composable
private fun StatTile(title: String, value: String, caption: String, modifier: Modifier = Modifier) {
    GlassCard(elevation = CardDefaults.cardElevation(defaultElevation = 5.dp), modifier = modifier, shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, color = Muted, fontSize = 12.sp)
            Text(value, color = NavyDeep, fontSize = 21.sp, fontWeight = FontWeight.Black)
            Text(caption, color = Muted, fontSize = 12.sp)
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun PortalOrders(
    api:ApiClient,
    deliveredOnly:Boolean=false,
    abandonedOrder:JSONObject?=null,
    onContinueAbandoned:(JSONObject)->Unit={},
    onDeleteAbandoned:()->Unit={},
    onNavigate:(String)->Unit={},
    onOpen:(JSONObject)->Unit,
) {
    var loading by remember {mutableStateOf(true)}
    var error by remember {mutableStateOf("")}
    var group by remember {mutableStateOf(if(deliveredOnly)"delivered" else "all")}
    var query by remember {mutableStateOf("")}
    var orders by remember {mutableStateOf(emptyList<JSONObject>())}
    var retry by remember {mutableIntStateOf(0)}
    LaunchedEffect(retry) {
        loading=true;error=""
        try {orders=(api.get("/api/orders") as JSONArray).objects().sortedByDescending{it.i("id")}}
        catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(e:Exception){error=e.message?:"دریافت سفارش‌ها ناموفق بود"}finally{loading=false}
    }
    val term=asciiDigits(query).trim()
    val filtered=orders.filter {o->
        val delivered=o.s("status")=="تحویل شد"
        (!deliveredOnly || (delivered && orderHasSerials(o))) && when(group){"delivered"->delivered;"abandoned"->false;"pending"->o.s("status").contains("انتظار");"preparing"->o.s("status").contains("آماده");"shipped"->o.s("status")=="ارسال شد";else->true}&&
            (term.isBlank()||listOf(o.s("number"),o.s("status"),o.s("payment_status"),orderItemsDescription(o)).any {asciiDigits(it).contains(term,true)})
    }
    LazyColumn(Modifier.fillMaxSize().background(Color.Transparent).padding(horizontal=20.dp),contentPadding=PaddingValues(top=12.dp,bottom=28.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
        if(!deliveredOnly&&abandonedOrder!=null&&group in setOf("all","abandoned"))item {
            ApprovedSurface {Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Text("سفارشات رها شده",color=ApprovedPalette.ink,fontWeight=FontWeight.Bold,fontSize=14.sp)
                Text("یک سفارش تکمیل‌نشده ذخیره شده است؛ معتبر تا ساعت ۲۴ امروز به وقت تهران.",color=ApprovedPalette.muted,fontSize=13.sp)
                val preview=cartFromDraft(abandonedOrder)
                if(preview.isNotEmpty())Text(preview.joinToString(" • "){"${shortProductName(it.product)} × ${faNumber(it.qty)}"},color=ApprovedPalette.ink,fontSize=13.sp)
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    ApprovedButton("ادامه سفارش",{onContinueAbandoned(abandonedOrder)},modifier=Modifier.weight(1f))
                    ApprovedButton("حذف سفارش",onDeleteAbandoned,secondary=true,modifier=Modifier.weight(1f))
                }
            }}
        }
        if(!deliveredOnly)item {
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                ProfileShortcut("سریال‌های من", Icons.Default.QrCode2, Orange, Modifier.fillMaxWidth()) {onNavigate("serials")}
                ProfileShortcut("فاکتورهای من", Icons.AutoMirrored.Filled.ReceiptLong, Orange, Modifier.fillMaxWidth()) {onNavigate("documents")}
                ApprovedButton("سفارش جدید", {onNavigate("new")})
            }
        }
        item {ApprovedSearchBox(query,{query=it},"جست‌وجوی شماره سفارش یا کالا")}
        if(!deliveredOnly)item {
            val filters = mapOf("all" to "همه","pending" to "در انتظار تأیید","preparing" to "در حال آماده‌سازی","shipped" to "ارسال‌شده","abandoned" to "رهاشده","delivered" to "تحویل‌شده")
            var expanded by remember { mutableStateOf(false) }
            Box {
                OutlinedButton(onClick={expanded=true}) { Icon(Icons.Default.FilterList,null); Text("فیلتر سفارش‌ها · "+filters[group].orEmpty()) }
                DropdownMenu(expanded=expanded,onDismissRequest={expanded=false}) {
                    filters.forEach { (key,label) -> DropdownMenuItem(text={Text(label)},onClick={group=key;expanded=false}) }
                }
            }
        }
        when {
            loading->item{LoadingPane()}
            error.isNotBlank()->item {
                DesignState("دریافت سفارش‌ها ناموفق بود",error,R.drawable.design_offline)
                ApprovedButton("تلاش دوباره",{retry++})
            }
            filtered.isEmpty()&&deliveredOnly->item {
                if(term.isEmpty()) DesignNotice("هنوز سریالی برای سفارش‌های تحویل‌شده ثبت نشده است.")
                else DesignNotice("سفارش دارای سریال مطابق جست‌وجو پیدا نشد.")
            }
            group=="abandoned" && abandonedOrder!=null -> Unit
            filtered.isEmpty()->item {
                DesignState(if(orders.isEmpty())"هنوز سفارشی ندارید" else "سفارشی پیدا نشد",
                    if(orders.isEmpty())"پس از ثبت اولین سفارش، وضعیت و جزئیات آن را اینجا می‌بینید." else "فیلتر یا عبارت جستجو را تغییر دهید.",
                    R.drawable.design_empty_orders)
                ApprovedButton(if(orders.isEmpty())"ثبت اولین سفارش" else "پاک کردن جستجو و فیلترها",
                    {if(orders.isEmpty())onNavigate("new") else {query="";group=if(deliveredOnly)"delivered" else "all"}})
                Spacer(Modifier.height(16.dp));ApprovedButton("مشاهده قیمت‌ها",{onNavigate("catalog")},secondary=true)
            }
            else->items(filtered,key={it.i("id")}) { order ->
                if(deliveredOnly) SerialOrderCard(order) { onOpen(order) }
                else ApprovedOrderCard(order) { onOpen(order) }
            }
        }
    }
}
@Composable
private fun PortalOrderDetails(api:ApiClient,initialOrder:JSONObject,onBack:()->Unit,onProforma:()->Unit,onAmendmentResolved:()->Unit,me:JSONObject=JSONObject(),onSerials:()->Unit={},onSectionChanged:(Boolean)->Unit={},backRequest:Int=0,onOrderUpdated:(JSONObject)->Unit={},onRevise:(JSONObject)->Unit={}) {
    var order by remember(initialOrder.i("id")) {mutableStateOf(initialOrder)}
    var refreshing by remember {mutableStateOf(false)}
    val orderService = remember(api) {OrderCheckoutService(OrderRepository(api))}
    val scope=rememberCoroutineScope()
    var cancelView by remember {mutableStateOf(false)}
    var cancelling by remember {mutableStateOf(false)}
    var reason by remember {mutableStateOf("")}
    var error by remember {mutableStateOf("")}
    var cancelSent by remember {mutableStateOf(false)}
    val total=order.l("approved_total").takeIf {it>0}?:order.l("estimated_total")
    val delivered=order.s("status")=="تحویل شد"
    val canCancel=order.s("status") !in listOf("ارسال شد","تحویل شد","لغو شد")
    fun refreshOrder() {
        if(refreshing)return
        scope.launch {
            refreshing=true
            try {order=orderService.find(order.i("id"));onOrderUpdated(order);error=""}
            catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(e:Exception){error=e.message?:"به‌روزرسانی وضعیت ناموفق بود"}
            finally {refreshing=false}
        }
    }
    LaunchedEffect(initialOrder.i("id")){refreshOrder()}
    val detailPage = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(cancelView) {
        detailPage.scrollToItem(0)
        onSectionChanged(cancelView)
    }
    LaunchedEffect(backRequest){if(backRequest>0)cancelView=false}
    BackHandler(cancelView){if(!cancelling)cancelView=false}
    LazyColumn(Modifier.fillMaxSize().padding(horizontal=16.dp),state=detailPage,contentPadding=PaddingValues(top=12.dp,bottom=28.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        if(error.isNotBlank())item {ErrorBanner(error){error=""}}
        if(cancelSent)item {DesignNotice("درخواست لغو ثبت شد و در انتظار بررسی است.")}
        if(cancelView) {
            item {DesignNotice("لغو سفارش\n\nآیا از لغو سفارش "+faDigits(order.s("number"))+" مطمئن هستید؟")}
            item {ApprovedSurface {Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Text(faDigits(order.s("number")),color=Ink,fontSize=18.sp,fontWeight=FontWeight.Bold)
                Text(orderItemsDescription(order)+" • "+order.s("status"),color=Muted,fontSize=14.sp)
            }}}
            item {DesignField("علت لغو — الزامی",reason,{reason=it.take(250)},"دلیل درخواست لغو را بنویسید",singleLine=false)}
            item {Text("برای ثبت درخواست، علت لغو را وارد کنید.",color=Muted,fontSize=12.sp)}
            item {GhadirButton(if(cancelling)"در حال ثبت…" else "ثبت درخواست لغو",{
                scope.launch {
                    cancelling=true;error=""
                    try {
                        api.post("/api/customer-order/cancel-request",JSONObject().put("id",order.i("id")).put("reason",reason.trim()).put("note",""))
                        cancelSent=true;cancelView=false
                    }catch(e:kotlinx.coroutines.CancellationException){throw e}
                    catch(e:Exception){error=e.message?:"ثبت درخواست لغو ناموفق بود"}finally{cancelling=false}
                }
            },enabled=reason.trim().isNotBlank()&&!cancelling)}
            item {GhadirButton("انصراف و نگهداری سفارش",{cancelView=false},secondary=true,enabled=!cancelling)}
        } else {
            item { ApprovedOrderSummary(order, me, total) }
            item(key = "amendment") { OrderAmendmentPanel(api, order, onAmendmentResolved) }
            items(order.arr("purchase_items").objects().ifEmpty {order.arr("items").objects()}) { line ->
                ApprovedOrderProduct(line)
            }
            val correction = order.obj("customer_correction")
            if (correction.s("status") == "requested") {
                item { DesignNotice("درخواست اصلاح سفارش\n\n" + correction.s("reason")) }
                val label = if (correction.has("settlement_amounts")) "ادامه خرید با شرایط اعلام‌شده" else "اصلاح و ارسال دوباره"
                item { GhadirButton(label, { onRevise(order) }) }
                val proofs = order.obj("native_settlement").arr("proofs").objects()
                if (proofs.isNotEmpty()) item {
                    val repository = remember(api) { OrderFollowupRepository(api) }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("مدارک قبلی سفارش", color = Ink)
                        proofs.forEachIndexed { index, proof -> StoredOrderProof(repository, order.i("id"), proof, index + 1) }
                    }
                }
            } else if (correction.s("status") == "resubmitted") {
                item { DesignNotice("سفارش اصلاح‌شده برای بررسی شرکت فرستاده شد.") }
            }
            item { IranKishOrderPaymentActions(api, order, onConfirmed = { refreshOrder() }) }
            if (correction.s("status") != "requested") item { OrderProofActions(api, order) { refreshOrder() } }
            item { CustomerCreditRepayment(api, order) }
            item {OrderDeliveryTimeline(order.s("status"),order.s("approval_status"))}
            item(key = "shipping-receipts") { OrderShippingReceipts(api, order.i("id")) }
            item {GhadirButton(if(refreshing)"در حال به‌روزرسانی…" else "به‌روزرسانی وضعیت",{refreshOrder()},enabled=!refreshing,secondary=true)}
            if(order.s("rejection_reason").isNotBlank())item {DesignNotice("علت عدم تأیید شرکت\n\n"+order.s("rejection_reason"))}
            item {ApprovedSurface {Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Text("اطلاعات تحویل",color=Ink,fontSize=20.sp,fontWeight=FontWeight.Bold)
                DetailLine("گیرنده",order.s("customer_name").ifBlank {me.obj("customer").s("name")})
                DetailLine("شرکت",order.s("customer_company").ifBlank {me.obj("customer").s("company")})
                val snapshot=order.obj("delivery_address")
                val shipping=order.s("shipping_address").ifBlank {listOf(snapshot.s("province"),snapshot.s("city"),snapshot.s("address")).filter{it.isNotBlank()}.joinToString("، ")}
                if(shipping.isNotBlank())Text("نشانی: "+shipping,color=Ink,fontSize=14.sp)
                if(order.s("shipping_type").isNotBlank())DetailLine("روش ارسال", carrierLabel(order.s("shipping_type")))
                if (order.s("suggested_shipping_date").isNotBlank()) DetailLine("تاریخ پیشنهادی ارسال", faDigits(order.s("suggested_shipping_date")))
                if(order.s("tracking_code").isNotBlank())DetailLine("کد مرسوله",faDigits(order.s("tracking_code")))
            }}}
            if (delivered && orderHasSerials(order)) item { GhadirButton("مشاهده و دریافت سریال‌ها", onSerials) }
            item {GhadirButton("فاکتورهای من",onProforma,secondary=true)}
            if(canCancel&&!cancelSent)item {GhadirButton("درخواست لغو سفارش",{cancelView=true;error=""},secondary=true)}
            if(order.s("notes").isNotBlank())item {DesignNotice(order.s("notes"))}
            items(order.arr("history").objects().takeLast(8).reversed()) {h->ApprovedSurface {Column(Modifier.fillMaxWidth().padding(14.dp)) {
                Text(h.s("action"),color=Ink,fontSize=12.sp)
                Text(formatDateFa(h.s("at"))+" • "+h.s("by"),color=Muted,fontSize=12.sp)
            }}}
        }
    }
}
@Composable
internal fun DetailLine(title: String, value: String, highlight: Boolean = false) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, color=Muted, fontSize=12.sp, lineHeight=20.sp, modifier=Modifier.width(110.dp), textAlign=TextAlign.Start)
        Text(value, color = Ink, fontWeight=FontWeight.Bold, fontSize=14.sp, lineHeight=23.sp,
            modifier=Modifier.weight(1f), textAlign=TextAlign.Start)
    }
}

internal val NullableJsonSaver = Saver<JSONObject?, String>(
    save = { it?.toString().orEmpty() },
    restore = { if(it.isBlank()) null else JSONObject(it) }
)
internal fun cachedJsonSaver(context:android.content.Context):Saver<JSONObject,String> {
    val directory=java.io.File(context.cacheDir,"checkout-state").apply {mkdirs()}
    val file=java.io.File(directory,java.util.UUID.randomUUID().toString()+".json")
    return Saver(save={ value ->
        runCatching {file.writeText(value.toString());file.name}.getOrDefault("")
    },restore={ name ->
        if(!name.matches(Regex("[a-f0-9-]+\\.json"))) JSONObject().put("restore_failed",true)
        else runCatching {JSONObject(java.io.File(directory,name).readText())}.getOrElse {JSONObject().put("restore_failed",true)}
    })
}
internal val JsonSaver = Saver<JSONObject, String>(save={it.toString()}, restore={JSONObject(it)})

private val CartSaver = Saver<List<CartLine>, String>(
    save = { lines -> JSONArray().apply { lines.forEach { line ->
        put(JSONObject().put("product",line.product).put("qty",line.qty).put("priceKey",line.priceKey)
            .put("priceLabel",line.priceLabel).put("unit",line.unit).put("panelSwitch",line.panelSwitch))
    } }.toString() },
    restore = { JSONArray(it).objects().map { row -> CartLine(row.s("product"),row.i("qty"),row.s("priceKey"),row.s("priceLabel"),row.l("unit"),row.s("panelSwitch")) } }
)


private fun discountForOfferNative(offer: JSONObject?, cart: List<CartLine>): Long {
    if (offer == null) return 0L
    val products = offer.optJSONArray("products")?.strings()?.toSet()
        ?: setOf(offer.s("product")).filter { it.isNotBlank() }.toSet()
    val eligible = OrderOfferScope(products).eligibleAmount(cart)
    if (eligible <= 0L) return 0L
    val value = offer.l("discount_value").coerceAtLeast(0L)
    return when (offer.s("discount_type")) {
        "percent" -> minOf(eligible, (eligible / 100L) * minOf(100L, value) + (eligible % 100L) * minOf(100L, value) / 100L)
        "amount" -> minOf(eligible, value)
        else -> 0L
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PortalNewOrder(
    api:ApiClient,
    initialOfferCode:String="",
    initialProduct:String="",
    initialGroup:String="serial",
    restoreDraft:JSONObject?=null,
    abandonedBanner:JSONObject?=null,
    revisionOrder:JSONObject?=null,
    onProductConsumed:()->Unit={},
    onBusyChanged:(Boolean)->Unit={},
    onDraftSnapshot:(JSONObject?)->Unit={},
    onClearAbandoned:()->Unit={},
    onRestoreConsumed:()->Unit={},
    onStageChanged:(String)->Unit={},
    backRequest:Int=0,
    onSuccess:(JSONObject)->Unit,
) {
    val checkoutService = remember(api) { OrderCheckoutService(OrderRepository(api)) }
    val agentTermsLocked = revisionOrder?.obj("customer_correction")?.has("settlement_amounts") == true
    val lockedTotal = if (agentTermsLocked) revisionOrder?.l("estimated_total") else null
    val cartService = remember { OrderCartService(OrderPolicy(BuildConfig.ORDER_MAXIMUM_QUANTITY, BuildConfig.ORDER_SERIAL_TIER_THRESHOLD)) }
    val scope=rememberCoroutineScope()
    val listState=androidx.compose.foundation.lazy.rememberLazyListState()
    var loading by remember {mutableStateOf(true)}
    val intake = rememberOrderIntake(api)
    var deferredDate by remember { mutableStateOf("") }
    LaunchedEffect(api,intake.pricesCurrent) {
        deferredDate=""
        if(!intake.pricesCurrent && revisionOrder==null) {
            try {
                val window=api.request("GET","/api/order-pricing-window",null) as JSONObject
                deferredDate=if(window.isNull("deferred_date")) "" else window.s("deferred_date")
            } catch(cancelled:kotlinx.coroutines.CancellationException){throw cancelled}
            catch(_:Exception){ /* Older hosts retain the established settlement flow. */ }
        }
    }
    var step by rememberSaveable {mutableIntStateOf(0)}
    var submitting by remember {mutableStateOf(false)}
    var evidenceBusy by remember {mutableStateOf(false)}
    var settlementAttempt by rememberSaveable { mutableIntStateOf(0) }
    var settlementDialog by rememberSaveable { mutableStateOf("") }
    var offerOnlineBalance by rememberSaveable { mutableStateOf(false) }
    var canOfferOnlineBalance by remember { mutableStateOf(false) }
    var openOnlineBalance by remember { mutableStateOf(false) }
    var settlementChoiceError by rememberSaveable { mutableStateOf("") }
    var shippingAttempted by rememberSaveable { mutableStateOf(false) }
    var error by remember {mutableStateOf("")}
    var retry by remember {mutableIntStateOf(0)}
    var products by remember {mutableStateOf(emptyList<JSONObject>())}
    var offers by remember {mutableStateOf(emptyList<JSONObject>())}
    var offersReady by remember { mutableStateOf(false) }
    var offersError by remember { mutableStateOf("") }
    var offersRetry by remember { mutableIntStateOf(0) }
    var deliveryReady by remember { mutableStateOf(false) }
    var deliveryError by remember { mutableStateOf("") }
    var deliveryRetry by remember { mutableIntStateOf(0) }
    var addresses by remember {mutableStateOf(emptyList<JSONObject>())}
    var customer by remember {mutableStateOf(JSONObject())}
    var productQuery by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable(stateSaver=NullableJsonSaver) {mutableStateOf<JSONObject?>(null)}
    var group by rememberSaveable {mutableStateOf("serial")}
    var panelTier by rememberSaveable {mutableStateOf("panel_cash")}
    var panelSwitch by rememberSaveable { mutableStateOf("") }
    var productSwitches by remember { mutableStateOf(JSONObject()) }
    val panelSwitches=productSwitches.arr(selected?.s("name").orEmpty()).strings()
    var switchLoadFailed by remember { mutableStateOf(false) }
    var switchOptionsLoaded by remember { mutableStateOf(false) }
    var switchRetry by remember { mutableIntStateOf(0) }
    LaunchedEffect(api, switchRetry) {
        switchLoadFailed = false
        switchOptionsLoaded = false
        try {
            val response = api.request("GET", "/api/native/panel-switches", null) as JSONObject
            productSwitches=response.obj("products")
            switchOptionsLoaded = true
            switchLoadFailed=false
        } catch (failure: kotlinx.coroutines.CancellationException) {
            throw failure
        } catch (_: Exception) {
            switchLoadFailed = true
        }
    }
    var qtyText by rememberSaveable {mutableStateOf("1")}
    var shippingMethod by rememberSaveable {mutableStateOf("")}
    var suggestedShippingDate by rememberSaveable { mutableStateOf("") }
    val shippingMethods=remember {BuildConfig.ORDER_SHIPPING_METHODS.split("|")}
    var selectedAddressId by rememberSaveable {mutableStateOf("")}
    val context=LocalContext.current
    // Receipt images can exceed Android's saved-instance-state transaction limit.
    val settlementSaver=remember(context) { cachedJsonSaver(context) }
    var paymentId by rememberSaveable { mutableStateOf("") }
    var paymentConfirmed by rememberSaveable { mutableStateOf(false) }
    var confirmWalletReturn by rememberSaveable { mutableStateOf(false) }
    var settlement by rememberSaveable(stateSaver=settlementSaver) {mutableStateOf(JSONObject())}
    var invoiceType by rememberSaveable {mutableStateOf("")}
    var notes by rememberSaveable {mutableStateOf("")}
    var optionSheet by rememberSaveable {mutableStateOf("")}
    var promoCode by rememberSaveable {mutableStateOf(initialOfferCode)}
    var appliedOffer by rememberSaveable(stateSaver=NullableJsonSaver) {mutableStateOf<JSONObject?>(null)}
    var promoMessage by rememberSaveable {mutableStateOf("")}
    var cart by rememberSaveable(stateSaver=CartSaver) {mutableStateOf(emptyList<CartLine>())}
    LaunchedEffect(settlement) {
        if(settlement.b("restore_failed")){step=1;error="اطلاعات تسویه بازیابی نشد؛ لطفاً دوباره تکمیل کنید.";settlement=defaultSplitSettlement(0L)}
    }
    var restoreApplied by rememberSaveable {mutableStateOf(false)}
    var checkoutPaymentAmount by rememberSaveable { mutableStateOf(0L) }
    LaunchedEffect(paymentConfirmed) {
        if (paymentConfirmed) listState.scrollToItem(0)
    }
    LaunchedEffect(submitting,evidenceBusy){onBusyChanged(submitting||evidenceBusy)}
    DisposableEffect(Unit){onDispose{onBusyChanged(false)}}
    LaunchedEffect(error) {if(error.isNotBlank())listState.scrollToItem(0)}
    LaunchedEffect(step) {listState.scrollToItem(0);onStageChanged(when(step){1->"نحوه تسویه";2->"نحوه ارسال";3->"مشاهده سبد و ثبت نهایی";else->"ثبت سفارش"})}
    BackHandler(submitting) { /* Keep the pending request alive until the server responds. */ }
    LaunchedEffect(initialProduct,products) {
        if(initialProduct.isNotBlank()&&products.isNotEmpty()) {
            selected=products.firstOrNull { it.s("name")==initialProduct }
            group=initialGroup;step=0;onProductConsumed()
        }
    }
    LaunchedEffect(initialOfferCode) { if(initialOfferCode.isNotBlank()) { promoCode=initialOfferCode;appliedOffer=null } }
    LaunchedEffect(api, retry) {
        loading = true
        error = ""
        try {
            products = (api.get("/api/catalog") as JSONArray).objects().filter(::catalogInStock)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.message ?: "دریافت موجودی کالا ناموفق بود"
        } finally {
            loading = false
        }
    }
    LaunchedEffect(api, offersRetry) {
        offersError = ""
        try {
            offers = (api.get("/api/offers") as JSONArray).objects().filter {
                !it.b("used_by_customer") || it.s("promo_code") == revisionOrder?.s("promo_code")
            }
            offersReady = true
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            offersError = failure.message ?: "دریافت طرح‌ها و کدهای تخفیف ناموفق بود"
        }
    }
    LaunchedEffect(api, deliveryRetry) {
        deliveryError = ""
        try {
            coroutineScope {
                val account = async { api.me().obj("customer") }
                val saved = async {
                    try {
                        (api.get("/api/addresses") as JSONArray).objects()
                    } catch (failure: ApiException) {
                        if (failure.status == 404) emptyList() else throw failure
                    }
                }
                customer = account.await()
                addresses = saved.await()
            }
            deliveryReady = true
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            deliveryError = failure.message ?: "دریافت نشانی‌های تحویل ناموفق بود"
        }
    }
    val matchingProducts = remember(products, productQuery) {
        if (productQuery.isBlank()) products else products.filter {
            it.s("name").contains(productQuery, true) || it.s("manufacturer").contains(productQuery, true)
        }
    }
    val qty=qtyText.toIntOrNull()?:0
    val priceKey=cartService.priceKey(group,panelTier,qty)
    val unit=selected?.obj("prices")?.l(priceKey)?:0L
    val subtotal=cart.sumOf {it.unit*it.qty}
    val discount=discountForOfferNative(appliedOffer,cart)
    val total=lockedTotal ?: (subtotal-discount).coerceAtLeast(0L)
    val agentReviewRequired = revisionOrder == null && cart.any { it.priceKey == "sales_agent" }
    LaunchedEffect(cart,step,selectedAddressId,invoiceType,settlement,notes,promoCode,appliedOffer,total,paymentId,shippingMethod,suggestedShippingDate) {
        if (revisionOrder == null) onDraftSnapshot(
            if (cart.isEmpty()) null else checkoutDraftFromState(cart,step,selectedAddressId,invoiceType,settlement,notes,promoCode,appliedOffer,keepEvidence=true).put("shippingMethod",shippingMethod).put("suggestedShippingDate", suggestedShippingDate)
                .put("online_checkout_id", paymentId),
        )
    }
    LaunchedEffect(total) {
        settlement=if(!settlement.b("split"))AgentSettlementPolicy().defaults(cart,total) else refreshSettlementTotals(settlement,total)
    }
    LaunchedEffect(restoreDraft,products,loading) {
        val draft=restoreDraft ?: return@LaunchedEffect
        if(restoreApplied||loading||(products.isEmpty()&&revisionOrder==null))return@LaunchedEffect
        restoreApplied=true
        cart = cartFromDraft(draft).map { line ->
            val currentPrice = products.firstOrNull { it.s("name") == line.product }?.obj("prices")?.l(line.priceKey)
            if (revisionOrder == null || agentTermsLocked || currentPrice == null || currentPrice <= 0) line else line.copy(unit = currentPrice)
        }
        step=draft.optInt("step").coerceIn(0,3)
        paymentId = draft.s("online_checkout_id")
        selectedAddressId=draft.s("selectedAddressId");shippingMethod=draft.s("shippingMethod");suggestedShippingDate=draft.s("suggestedShippingDate")
        invoiceType=draft.s("invoiceType")
        notes=draft.s("notes")
        promoCode=draft.s("promoCode")
        val restoredTotal=lockedTotal ?: cart.sumOf{it.unit*it.qty}.coerceAtLeast(0L)
        settlement=refreshSettlementTotals(draft.obj("settlement"),restoredTotal)
        val offerRaw=draft.s("appliedOffer")
        appliedOffer=if(offerRaw.isNotBlank())runCatching{JSONObject(offerRaw)}.getOrNull() else null
        onRestoreConsumed()
        onClearAbandoned()
    }
    val address = if (selectedAddressId.isBlank()) customer else addresses.firstOrNull { it.s("id") == selectedAddressId } ?: JSONObject()
    val addressText=listOf(address.s("province"),address.s("city"),address.s("address")).filter {it.isNotBlank()}.joinToString("، ")
    val receiver=listOf(customer.s("name"),customer.s("company")).filter {it.isNotBlank()}.joinToString(" • ")
    fun applyPromo() {
        val match=offers.firstOrNull {promoNorm(it.s("promo_code"))==promoNorm(promoCode)&&it.s("discount_type") in listOf("percent","amount")&&it.l("discount_value")>0}
        val amount=discountForOfferNative(match,cart)
        if(appliedOffer?.toString()!=match?.toString()) {
            // The discount changes the invoice total during the next composition.
            settlement=defaultSplitSettlement((subtotal-amount).coerceAtLeast(0L))
        }
        appliedOffer=if(amount>0)match else null
        promoMessage=if(amount>0)offerDiscountTextNative(match!!)+" اعمال شد." else "این کد برای کالاهای فعلی سفارش معتبر یا فعال نیست."
    }
    LaunchedEffect(initialOfferCode,offersReady,offers,cart) {
        val original = revisionOrder?.s("promo_code") ?: initialOfferCode
        if (offersReady && !agentTermsLocked && original.isNotBlank() && promoNorm(promoCode) == promoNorm(original) && cart.isNotEmpty()) applyPromo()
    }
    fun catalogEntry(product: JSONObject): OrderCatalogEntry = OrderCatalogEntry(
        product.s("name"), product.i("stock"),
        product.obj("prices").keys().asSequence().associateWith { product.obj("prices").l(it) },
    )
    fun checkout(): OrderCheckout {
        val refreshed=if(deferredDate.isNotBlank() && paymentId.isBlank()) defaultSplitSettlement(total) else refreshSettlementTotals(settlement,total)
        val checkoutPromoCode = if (agentTermsLocked) promoCode else appliedOffer?.s("promo_code").orEmpty()
        return OrderCheckout(cart,selectedAddressId,invoiceType,settlementPrimaryMethod(refreshed),refreshed,notes,checkoutPromoCode,
            revisionOrderId = revisionOrder?.i("id") ?: 0, revisionVersion = revisionOrder?.obj("customer_correction")?.i("version") ?: 0,
            deferredDate=if(paymentId.isBlank()) deferredDate else "", agentTermsLocked = agentTermsLocked, shippingMethod=shippingMethod, suggestedShippingDate=suggestedShippingDate)
    }
    fun changeQuantity(line:CartLine, next:Int) {
        val product=products.firstOrNull {it.s("name")==line.product} ?: return
        try {
            cart=cartService.changeQuantity(cart,line,catalogEntry(product),next)
            settlement=AgentSettlementPolicy().defaults(cart,total);error=""
        } catch(e:IllegalArgumentException) {error=e.message?:"تعداد نامعتبر است"}
    }
    val orderPayment = remember(api) { IranKishOrderPayment(api) }

    fun updatePayment() {
        if (submitting || paymentId.isBlank() || paymentConfirmed) return
        scope.launch {
            submitting = true
            error = ""
            try {
                val result = orderPayment.recheckCheckout(paymentId)
                paymentConfirmed = result.b("confirmed")
                if (!paymentConfirmed) {
                    if (result.b("expired") || result.b("failed")) {
                        paymentId = ""
                        checkoutPaymentAmount = 0L
                    }
                    error = if (result.b("failed")) "پرداخت ناموفق بود. می‌توانید سفارش را ویرایش کنید." else "پرداخت هنوز تأیید نشده است."
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "بررسی وضعیت پرداخت ناموفق بود"
            } finally {
                submitting = false
            }
        }
    }

    val gateway = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
    ) { updatePayment() }

    fun editOrder(nextStep: Int) {
        if (submitting || evidenceBusy || paymentConfirmed || (agentTermsLocked && nextStep < 1)) return
        if (paymentId.isBlank()) {
            step = nextStep
            return
        }
        scope.launch {
            submitting = true
            try {
                paymentConfirmed = orderPayment.releaseCheckout(paymentId)
                if (paymentConfirmed) {
                    error = "پرداخت تأیید شد. اکنون سفارش را ثبت کنید."
                } else {
                    paymentId = ""
                    checkoutPaymentAmount = 0L
                    error = ""
                    step = nextStep
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "بازگشت به ویرایش ممکن نشد."
            } finally {
                submitting = false
            }
        }
    }

    var handledBackRequest by rememberSaveable { mutableIntStateOf(backRequest) }
    LaunchedEffect(backRequest) {
        if (backRequest != handledBackRequest && step > 0) editOrder(step - 1)
        handledBackRequest=backRequest
    }
    val firstCheckoutStep = if (agentTermsLocked) 1 else 0
    BackHandler(step > firstCheckoutStep || evidenceBusy) { if (step > firstCheckoutStep) editOrder(step - 1) }

    if (settlementDialog.isNotBlank()) AlertDialog(
        onDismissRequest = { settlementDialog = "" },
        icon = { Icon(Icons.Default.WarningAmber, contentDescription = "اخطار", tint = Orange) },
        title = { Text(if (offerOnlineBalance) "ماندهٔ قابل پرداخت" else "بررسی مبلغ تسویه") },
        text = { Text(settlementDialog) },
        confirmButton = {
            TextButton(onClick = {
                if (offerOnlineBalance && canOfferOnlineBalance) openOnlineBalance = true
                settlementDialog = ""
            }) { Text(if (offerOnlineBalance && canOfferOnlineBalance) "پرداخت آنلاین مانده" else "متوجه شدم") }
        },
        dismissButton = if (offerOnlineBalance && canOfferOnlineBalance) {
            { TextButton(onClick = { settlementDialog = "" }) { Text("ویرایش تسویه") } }
        } else null,
    )

    var stalePriceConfirmed by remember { mutableStateOf(false) }
    var showStalePriceWarning by remember { mutableStateOf(false) }
    LaunchedEffect(intake.pricesCurrent) { if(intake.pricesCurrent)stalePriceConfirmed=false }
    fun submit() {
        if(submitting)return
        if(revisionOrder==null && !intake.enabled){error=intake.message;return}
        if(!deliveryReady || addressText.isBlank()||shippingMethod.isBlank()){shippingAttempted=true;step=2;return}
        if(!paymentConfirmed && cart.any {line -> val p=products.firstOrNull {it.s("name")==line.product};p==null||!catalogInStock(p)||cart.filter{it.product==line.product}.sumOf{it.qty.toLong()}>p.i("stock")}) {
            error="موجودی سبد را دوباره بررسی کنید";if(!agentTermsLocked)step=0;return
        }
        val reviewed = checkout()
        val validation=checkoutService.validation(reviewed)
        if(settlementAllocated(reviewed.settlement)!=total){
            step=1;offerOnlineBalance=false;settlementDialog="جمع مبلغ‌های تسویه باید برابر مبلغ فاکتور باشد.";return
        }
        if(validation.isNotBlank()){
            step=if(invoiceType.isBlank())0 else 1
            if(step==0) error=validation else {settlementChoiceError=validation;settlementAttempt++}
            return
        }
        if(!agentTermsLocked&&promoCode.isNotBlank()&&(appliedOffer==null||discount<=0)){error="کد تخفیف را ابتدا اعمال و بررسی کنید";step=0;return}
        submitting=true;error=""
        scope.launch {
            try {
                if(revisionOrder==null) {
                    val latest=OrderIntakeClient(api).load()
                    if(!latest.enabled)throw ApiException(409,latest.message)
                    if(!latest.pricesCurrent && !stalePriceConfirmed) {
                        showStalePriceWarning=true
                        return@launch
                    }
                }

                val online = CashDepositRows.requiresOnline(reviewed.settlement)
                if (online && !paymentConfirmed) {
                    if (paymentId.isNotBlank()) {
                        val existing = orderPayment.recheckCheckout(paymentId)
                        paymentConfirmed = existing.b("confirmed")
                        if (!paymentConfirmed && (existing.b("expired") || existing.b("failed"))) {
                            paymentId = ""
                            checkoutPaymentAmount = 0L
                        }
                    }
                    if (paymentId.isBlank() && !paymentConfirmed) {
                        val result = checkoutService.preparePayment(reviewed)
                        paymentId = result.s("checkout_id")
                        checkoutPaymentAmount = CashDepositRows.onlineAmount(reviewed.settlement)
                        paymentConfirmed = result.b("confirmed")
                    }
                    if (!paymentConfirmed) {
                        gateway.launch(IranKishPaymentActivity.intent(context, orderPayment.launchUri(paymentId)))
                    }
                    return@launch
                }
                val order=checkoutService.submit(reviewed, if (online) paymentId else "")
                paymentId = ""; checkoutPaymentAmount = 0L; paymentConfirmed = false
                cart=emptyList();step=0;settlement=defaultSplitSettlement(0);notes="";promoCode="";appliedOffer=null
                selected=null;selectedAddressId="";invoiceType="";optionSheet="";promoMessage=""
                onSuccess(order)
            }catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(e:Exception){error=e.message?:"ثبت سفارش ناموفق بود"}
            finally{submitting=false}
        }
    }
    if(showStalePriceWarning) AlertDialog(onDismissRequest={showStalePriceWarning=false},
        title={Text("قیمت‌ها به‌روز نمی‌باشند")},
        text={Text("ساعت سفارش‌گیری از ۹ تا ۱۸ به وقت تهران است. سفارش با اطلاع از این وضعیت ادامه یابد؟")},
        confirmButton={TextButton(onClick={showStalePriceWarning=false;stalePriceConfirmed=true;submit()}) {Text("ادامه سفارش")}},
        dismissButton={TextButton(onClick={showStalePriceWarning=false}) {Text("بازگشت")}})
    if(loading){LoadingPane();return}
    Column(Modifier.fillMaxSize()) {
    LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal=20.dp),state=listState,contentPadding=PaddingValues(top=12.dp,bottom=16.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
        if(error.isNotBlank())item {ErrorBanner(error){error=""};if(products.isEmpty())ApprovedButton("تلاش دوباره",{retry++})}
        if(revisionOrder==null && (!intake.enabled || !intake.pricesCurrent)) item {OrderIntakeNotice(intake)}
        if(deferredDate.isNotBlank() && paymentId.isBlank()) item {DesignNotice("سفارش با قیمت روز بعد بررسی می‌شود. تسویه پس از اعلام قیمت و تأیید شما انجام می‌شود.")}
        if (revisionOrder != null) item { DesignNotice(revisionOrder.obj("customer_correction").s("reason")) }
        if(abandonedBanner!=null&&cart.isEmpty()&&restoreDraft==null)item {
            ApprovedSurface {Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                DesignNotice("سفارش تکمیل نشده دارید. می‌توانید همان سفارش را ادامه دهید.")
                ApprovedButton("ادامه همان سفارش",{
                    val restored=cartFromDraft(abandonedBanner)
                    val restoredTotal=restored.sumOf{it.unit*it.qty}.coerceAtLeast(0L)
                    cart=restored
                    step=abandonedBanner.optInt("step").coerceIn(0,3)
                    paymentId = abandonedBanner.s("online_checkout_id")
                    selectedAddressId=abandonedBanner.s("selectedAddressId");shippingMethod=abandonedBanner.s("shippingMethod");suggestedShippingDate=abandonedBanner.s("suggestedShippingDate")
                    invoiceType=abandonedBanner.s("invoiceType")
                    notes=abandonedBanner.s("notes")
                    promoCode=abandonedBanner.s("promoCode")
                    settlement=refreshSettlementTotals(abandonedBanner.obj("settlement"),restoredTotal)
                    val offerRaw=abandonedBanner.s("appliedOffer")
                    appliedOffer=if(offerRaw.isNotBlank())runCatching{JSONObject(offerRaw)}.getOrNull() else null
                    onClearAbandoned()
                })
            }}
        }
        item { ApprovedCheckoutProgress(step) }
        if(step==0) {
            item { ApprovedSearchBox(productQuery, {productQuery=it}, "جست‌وجوی کالا یا مدل") }
            item {Text("۱. انتخاب کالا",color=ApprovedPalette.ink,fontSize=18.sp,fontWeight=FontWeight.Bold)}
            item {ApprovedSurface {Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SharpPortalIcon(Icons.Default.ShoppingCart, Orange)
                    Text("انتخاب دستگاه", color = Ink, fontWeight = FontWeight.Bold)
                }
                CheckoutDeviceChooser(
                    matchingProducts,
                    selected?.let(::deviceModelLabel).orEmpty(), ::deviceModelLabel,
                ) { selected = it; panelSwitch = "" }
                selected?.let { product ->
                    Text(deviceModelLabel(product), color=ApprovedPalette.ink, fontWeight=FontWeight.Bold, fontSize=16.sp, lineHeight=26.sp)
                }
                val groups = listOf("agent" to "عامل فروش", "panel" to "ثبت در پنل", "serial" to "سریال آزاد")
                DropdownField("نوع همکاری", groups.firstOrNull { it.first == group }?.second ?: "انتخاب نوع همکاری",
                    groups, { it.second }, icon = Icons.Default.Handshake) { group = it.first }
                if (group == "panel") {
                    DropdownField("نوع خرید پنل",catalogPriceRows("panel").first {it.first==panelTier}.second,catalogPriceRows("panel"),{it.second}, icon = Icons.Default.Storefront){panelTier=it.first}
                    if (switchLoadFailed) {
                        ApprovedButton("دریافت دوبارهٔ سوئیچ‌ها", { switchRetry++ }, secondary = true)
                    } else if (panelSwitches.isNotEmpty()) {
                        DropdownField("مدل سوئیچ", panelSwitch.takeIf { it in panelSwitches } ?: "انتخاب سوئیچ", panelSwitches, { it }, icon = Icons.Default.SwapHoriz) { panelSwitch = it }
                    }
                }
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Text("تعداد",color=ApprovedPalette.muted,fontSize=12.sp,modifier=Modifier.weight(1f))
                    TextButton(onClick={qtyText=(qty.toLong()+1).coerceAtMost((selected?.i("stock")?:0).toLong()).toString()},enabled=selected!=null&&qty<(selected?.i("stock")?:0)) {Text("+",color=ApprovedPalette.ink)}
                    androidx.compose.foundation.text.BasicTextField(qtyText,{qtyText=asciiDigits(it).filter(Char::isDigit).take(10)},
                        modifier=Modifier.width(100.dp).heightIn(min=48.dp).semantics {contentDescription="تعداد کالا"},singleLine=true,
                        keyboardOptions=androidx.compose.foundation.text.KeyboardOptions(keyboardType=androidx.compose.ui.text.input.KeyboardType.Number),
                        textStyle=MaterialTheme.typography.bodyMedium.copy(color=ApprovedPalette.ink,textAlign=TextAlign.Center),
                        decorationBox={inner->Box(Modifier.fillMaxWidth().heightIn(min=48.dp),contentAlignment=Alignment.Center){inner()}})
                    TextButton(onClick={qtyText=(qty-1).coerceAtLeast(1).toString()}){Text("−",color=ApprovedPalette.ink)}
                }
                if(selected!=null&&qty>(selected?.i("stock")?:0))Text("تعداد از موجودی کالا بیشتر است",color=Danger,fontSize=12.sp)
                DetailLine("قیمت واحد",if(unit>0)formatMoney(unit)+" تومان" else "—")
                ApprovedButton("افزودن به سبد خرید",{
                    val product=selected?:return@ApprovedButton
                    try {
                        val selectedSwitch = panelSwitch.takeIf { group == "panel" && it in panelSwitches }.orEmpty()
                        cart=cartService.add(cart,catalogEntry(product),qty,priceKey,selectedSwitch)
                        selected=null;qtyText="1";panelSwitch="";productQuery=""
                        settlement=AgentSettlementPolicy().defaults(cart,total);error=""
                    } catch(e:IllegalArgumentException) { error=e.message?:"افزودن کالا ناموفق بود" }
                },enabled=selected!=null&&unit>0&&qty>0&&qty<=(selected?.i("stock")?:0)&&
                    (group!="panel"||(switchOptionsLoaded&&(panelSwitches.isEmpty()||panelSwitch in panelSwitches))),secondary=true)
            }}}
            item {ApprovedSurface {Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Text("سبد سفارش",color=ApprovedPalette.ink,fontWeight=FontWeight.Bold)
                if(cart.isEmpty())Text("هنوز کالایی به سبد اضافه نشده است.",color=ApprovedPalette.muted,fontSize=12.sp)
                cart.forEach { line ->
                    key(line.stableKey) {
                        OrderLineCard(
                            line = line,
                            onIncrease = { changeQuantity(line, (line.qty.toLong() + 1).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()) },
                            onDecrease = { changeQuantity(line, line.qty - 1) },
                            onRemove = {
                                val product = products.firstOrNull { it.s("name") == line.product }
                                cart = if (product != null) cartService.remove(cart, line, catalogEntry(product))
                                    else cart.filterNot { it.stableKey == line.stableKey }
                                settlement = AgentSettlementPolicy().defaults(cart,total)
                            },
                        )
                    }
                }
                HorizontalDivider(color=Border)
                if(discount>0)DetailLine("تخفیف",formatMoney(discount)+" تومان")
                DetailLine("جمع سفارش",formatMoney(total)+" تومان")
            }}}
            item(key="order-options") {
                Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    Text("نوع فاکتور",color=ApprovedPalette.ink,fontWeight=FontWeight.Bold)
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        listOf("رسمی", "غیررسمی").forEach { choice ->
                            FilterChip(selected=invoiceType==choice,onClick={invoiceType=choice},
                                label={Text(choice)},modifier=Modifier.weight(1f),
                                leadingIcon={Icon(if(invoiceType==choice) Icons.Default.RadioButtonChecked else Icons.Default.RadioButtonUnchecked,null)},
                                colors=FilterChipDefaults.filterChipColors(containerColor=ApprovedPalette.surface,
                                    selectedContainerColor=ApprovedPalette.secondary,labelColor=ApprovedPalette.ink,selectedLabelColor=ApprovedPalette.accent))
                        }
                    }
                    CheckoutOptionCard("کد تخفیف",promoCode.ifBlank {"افزودن کد"},Icons.Default.LocalOffer,
                        Modifier.fillMaxWidth(),appliedOffer!=null){optionSheet="discount"}
                    CheckoutOptionCard("توضیحات",if(notes.isBlank())"افزودن یادداشت" else "یادداشت ثبت شد",Icons.Default.EditNote,
                        Modifier.fillMaxWidth(),notes.isNotBlank()){optionSheet="notes"}
                }
            }
        } else if(step==1) {
            item {Text("نحوه تسویه",color=ApprovedPalette.ink,fontWeight=FontWeight.Bold)}
            if (agentTermsLocked) item { DesignNotice("مبالغ این مرحله را شرکت تعیین کرده است. اطلاعات پرداخت و مدارک را تکمیل کنید.") }
            item {SettlementForm(api,total,invoiceType,settlement,amountsLocked=agentTermsLocked,agentReviewRequired=agentReviewRequired,onBusyChanged={evidenceBusy=it},validationAttempt=settlementAttempt,
                openOnlineBalance=openOnlineBalance, onOnlineBalanceHandled={openOnlineBalance=false},
                onOnlineBalanceAvailable={canOfferOnlineBalance=it}){settlement=it}}
            if(!agentTermsLocked && cart.any {it.priceKey=="sales_agent"}) item {
                DesignNotice("شرایط عامل فروش: ${faNumber(BuildConfig.AGENT_CASH_PERCENT)}٪ نقد و ${faNumber(100-BuildConfig.AGENT_CASH_PERCENT)}٪ چک. تغییر شرایط فقط پس از بررسی مدیر قابل تأیید است.")
                if(AgentSettlementPolicy().changed(cart,total,settlement)) DesignField("علت درخواست تغییر شرایط",settlement.s("agent_change_reason"),{settlement=JSONObject(settlement.toString()).put("agent_change_reason",it.take(BuildConfig.REQUEST_NOTE_LIMIT))},"درخواست برای مدیر ارسال می‌شود",singleLine=false,
                    fieldError=if(settlementAttempt>0 && settlement.s("agent_change_reason").isBlank()) "علت تغییر روش تسویه را وارد کنید." else "")
            }
            if(settlementChoiceError.isNotBlank()) item { Text(settlementChoiceError,color=Danger) }
            item {ApprovedButton("ادامه و ثبت تسویه",{
                val draft = checkout()
                val issue = checkoutService.validation(draft)
                error = ""
                settlementChoiceError = ""
                val balance = outstandingSettlementBalance(draft.settlement, total, agentTermsLocked || agentReviewRequired)
                offerOnlineBalance = false
                when {
                    balance > 0L -> {
                        offerOnlineBalance = canOfferOnlineBalance
                        settlementDialog = "ماندهٔ فاکتور " + formatMoney(balance) + " تومان است. " +
                            if (offerOnlineBalance) "می‌توانید مانده را آنلاین پرداخت کنید." else "مبلغ روش‌های تسویه را تکمیل کنید."
                    }
                    settlementAllocated(draft.settlement) != total -> settlementDialog = "جمع مبلغ‌های تسویه باید برابر مبلغ فاکتور باشد."
                    issue.isBlank() -> step = 2
                    issue == CashDepositRows.error(draft.settlement) || issue == SettlementProofRules.checkError(draft.settlement) ||
                        issue.startsWith("علت درخواست") || issue.startsWith("شرایط درخواست") -> settlementAttempt++
                    else -> settlementChoiceError = issue
                }
            },enabled=!evidenceBusy,modifier=Modifier.fillMaxWidth())}
            if (!agentTermsLocked) item {ApprovedButton("بازگشت و ویرایش",{editOrder(step - 1)},secondary=true)}
        } else if(step==2) {
            item { CheckoutArtworkHeading("اطلاعات ارسال", R.drawable.payment_ref_shipping) }
            item {
                when {
                    deliveryReady -> CheckoutAddressSection(api,customer,addresses,selectedAddressId,{selectedAddressId=it},{addresses=it})
                    deliveryError.isNotBlank() -> {
                        Text(deliveryError, color = Danger)
                        ApprovedButton("دریافت دوباره نشانی‌ها", { deliveryRetry++ }, secondary = true)
                    }
                    else -> Text("در حال دریافت نشانی‌های تحویل…", color = Muted)
                }
                if(shippingAttempted && addressText.isBlank()) Text("نشانی تحویل را انتخاب کنید.",color=Danger)
            }
            item {DesignField("گیرنده",receiver,{},"",enabled=false)}
            item {
                CarrierChoiceGrid(shippingMethods, shippingMethod) { shippingMethod = it }
                if(shippingAttempted && shippingMethod.isBlank()) Text("روش ارسال را انتخاب کنید.",color=Danger)
            }
            item { PersianDateSelectionField("تاریخ پیشنهادی ارسال", suggestedShippingDate, enabled = !submitting) { suggestedShippingDate = it } }
            item {ApprovedButton("مشاهده سبد و ثبت نهایی",{
                shippingAttempted=true
                if(addressText.isNotBlank() && shippingMethod.isNotBlank())step=3
            }, enabled = deliveryReady)}
            item {ApprovedButton("بازگشت به تسویه",{editOrder(step - 1)},secondary=true)}
        } else {
            val online = (deferredDate.isBlank() || paymentId.isNotBlank()) && CashDepositRows.requiresOnline(settlement)
            val showPaymentSuccess = online && paymentConfirmed
            val submitLabel = when {
                submitting -> "در حال پردازش…"
                online && !paymentConfirmed -> "پرداخت آنلاین"
                revisionOrder != null -> "ارسال سفارش اصلاح‌شده"
                deferredDate.isNotBlank() -> "ثبت برای اعلام قیمت روز بعد"
                agentReviewRequired -> "ارسال برای بررسی تسویه"
                else -> "تأیید و ثبت نهایی"
            }
            if (showPaymentSuccess) {
                item(key = "checkout-payment-success") {
                    PaymentSuccessCard(checkoutPaymentAmount) {
                        ApprovedButton(submitLabel, { submit() }, enabled = !submitting && cart.isNotEmpty() && (revisionOrder!=null || intake.enabled),
                            modifier = Modifier.fillMaxWidth())
                        if (paymentId.isNotBlank() && error.isNotBlank()) {
                            ApprovedButton("برگشت مبلغ به کیف پول", { confirmWalletReturn = true },
                                enabled = !submitting, secondary = true)
                        }
                    }
                }
            }
            item {
                CheckoutReceipt(
                    cart, invoiceType, if(deferredDate.isNotBlank()) "پس از تأیید قیمت روز بعد" else settlementSummaryLabel(refreshSettlementTotals(settlement, total)),
                    settlementRemaining(settlement, total), discount, total, appliedOffer?.s("promo_code").orEmpty(),
                    listOf("گیرنده" to receiver, "نشانی" to addressText, "روش ارسال" to carrierLabel(shippingMethod),
                        "تاریخ پیشنهادی ارسال" to faDigits(suggestedShippingDate)),
                    notes,
                )
            }
            PaymentProofSelection.active(settlement, settlementPrimaryMethod(settlement)).forEach { (kind, files) ->
                item(key = "review-$kind") {
                    SelectedProofReview(
                        if (kind == "cash") "رسید" else "چک", files,
                        onNote = { index, note -> settlement = PaymentProofSelection.note(settlement, kind, index, note) },
                        onRemove = if (kind == "cash" && settlement.has(CashDepositRows.field)) null else { index ->
                            settlement = JSONObject(settlement.toString()).also { next ->
                                PaymentProofSelection.set(next, kind, files.filterIndexed { i, _ -> i != index }.map { it.data })
                            }
                        },
                        enabled = !submitting && paymentId.isBlank() && !paymentConfirmed,
                    )
                }
            }
            if (online && paymentId.isNotBlank() && !paymentConfirmed) item {
                ApprovedButton("بررسی نتیجه پرداخت", { updatePayment() }, enabled = !submitting, secondary = true)
            }
            if (!showPaymentSuccess) item {
                ApprovedButton(submitLabel, { submit() }, enabled = !submitting && cart.isNotEmpty() && (revisionOrder!=null || intake.enabled))
            }
            item { ApprovedButton("بازگشت و ویرایش", { editOrder(step - 1) }, secondary = true, enabled = !submitting && !paymentConfirmed) }
        }
    }
    if (step == 0) {
        Surface(Modifier.fillMaxWidth()
            .semantics {contentDescription="خلاصه ثابت سفارش"},
            color=ApprovedPalette.surface, shadowElevation=4.dp) {
            ApprovedCheckoutSummary(total, cart.isNotEmpty()) {
                if(invoiceType.isBlank()) error="نوع فاکتور را انتخاب کنید" else {error="";step=if(deferredDate.isNotBlank() && paymentId.isBlank()) 2 else 1}
            }
        }
    }
    }
    if (confirmWalletReturn) {
        AlertDialog(
            onDismissRequest = { confirmWalletReturn = false },
            title = { Text("برگشت مبلغ به کیف پول") },
            text = { Text("سفارش ثبت نمی‌شود و مبلغ پرداخت‌شده به موجودی کیف پول شما اضافه می‌شود.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmWalletReturn = false
                    scope.launch {
                        submitting = true
                        try {
                            check(orderPayment.returnCheckoutToWallet(paymentId))
                            paymentId = ""; checkoutPaymentAmount = 0L; paymentConfirmed = false
                            error = ""
                            step = 1
                            android.widget.Toast.makeText(context, "مبلغ به کیف پول اضافه شد.", android.widget.Toast.LENGTH_LONG).show()
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            error = e.message ?: "برگشت مبلغ ناموفق بود."
                        } finally {
                            submitting = false
                        }
                    }
                }) { Text("تأیید برگشت مبلغ") }
            },
            dismissButton = { TextButton(onClick = { confirmWalletReturn = false }) { Text("انصراف") } },
        )
    }
    if(optionSheet.isNotBlank()) {
        val title = when(optionSheet){"discount"->"کد تخفیف";"invoice"->"نوع فاکتور";else->"توضیحات سفارش"}
        PortalPageDialog(title, {optionSheet=""}) {
            Column(Modifier.fillMaxWidth().padding(horizontal=20.dp).padding(bottom=24.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(16.dp)) {
                when(optionSheet) {
                    "discount"->{
                        DesignField("کد تخفیف",promoCode,{promoCode=promoNorm(it).take(24);appliedOffer=null;settlement=AgentSettlementPolicy().defaults(cart,total);promoMessage=""},"کد تخفیف را وارد کنید")
                        ApprovedButton("اعمال کد تخفیف",{applyPromo()},enabled=offersReady&&promoCode.isNotBlank()&&cart.isNotEmpty())
                        if (offersError.isNotBlank()) {
                            Text(offersError, color = Danger)
                            ApprovedButton("دریافت دوباره طرح‌ها", { offersRetry++ }, secondary = true)
                        } else if (!offersReady) {
                            Text("در حال دریافت طرح‌ها…", color = Muted)
                        }
                        if(promoMessage.isNotBlank())Text(promoMessage,color=if(appliedOffer!=null)Success else Danger)
                    }
                    "invoice"->DesignChoices(listOf("غیررسمی" to "غیررسمی","رسمی" to "رسمی"),invoiceType,{ choice ->
                        invoiceType=choice
                        if(choice=="غیررسمی" && settlement.b("cash_online")) {
                            settlement=JSONObject(settlement.toString()).also {
                                CashDepositRows.setMethods(it,CashDepositRows.depositEnabled(it),false,0L,agentTermsLocked)
                            }
                        }
                    })
                    else->{
                        DesignField("توضیحات سفارش — اختیاری",notes,{notes=it.take(500)},"توضیحات موردنیاز برای این سفارش",singleLine=false)
                        Text(faNumber(notes.length)+" از ۵۰۰ کاراکتر",color=ApprovedPalette.muted,fontSize=12.sp)
                    }
                }
                ApprovedButton("تأیید و بستن",{optionSheet=""},secondary=true)
            }
        }
    }
}
@Composable
private fun PortalCatalog(api: ApiClient, onBack: () -> Unit, onOrder: (String, String) -> Unit) {
    var group by rememberSaveable {mutableStateOf("serial")}
    var loading by remember {mutableStateOf(true)}
    var error by remember {mutableStateOf("")}
    var query by rememberSaveable {mutableStateOf("")}
    var products by remember {mutableStateOf(emptyList<JSONObject>())}
    var showFilters by rememberSaveable {mutableStateOf(false)}
    var modelFilter by rememberSaveable {mutableStateOf("همه مدل‌ها")}
    var manufacturerFilter by rememberSaveable {mutableStateOf("همه سازنده‌ها")}
    var selectedModel by rememberSaveable { mutableStateOf<String?>(null) }
    var retry by remember {mutableIntStateOf(0)}
    LaunchedEffect(retry) {
        loading=true;error=""
        try {products=(api.get("/api/catalog") as JSONArray).objects()}
        catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(e:Exception){error=e.message?:"قیمت‌های به‌روز دریافت نشد"}
        finally {loading=false}
    }
    val filtered=products.filter {p->
        val maker=p.s("manufacturer").ifBlank {"بدون سازنده"}
        val matches=query.isBlank()||listOf(p.s("name"),maker).any {it.contains(query,true)}
        catalogInStock(p)&&matches&&(modelFilter=="همه مدل‌ها"||p.s("name")==modelFilter)&&
            (manufacturerFilter=="همه سازنده‌ها"||maker==manufacturerFilter)
    }
    Column(Modifier.fillMaxSize().padding(horizontal=16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f)) { ApprovedSearchBox(query, {query=it}, "جست‌وجوی نام یا مدل کالا") }
        IconButton(onClick = { showFilters = true }) {
            Icon(Icons.Default.FilterList, contentDescription = "فیلتر لیست قیمت‌ها", tint = Ink)
        }
    }
    LazyColumn(Modifier.weight(1f).fillMaxWidth(),contentPadding=PaddingValues(bottom=12.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
        when {
            loading-> {
                item {Text("در حال دریافت قیمت‌ها…",color=ApprovedPalette.muted,fontSize=12.sp)}
                items(3){GlassSurface {Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                    Box(Modifier.fillMaxWidth(.6f).height(24.dp).clip(RoundedCornerShape(8.dp)).background(AppSecondary))
                    repeat(3){Box(Modifier.fillMaxWidth().height(32.dp).clip(RoundedCornerShape(8.dp)).background(AppSecondary))}
                }}}
            }
            error.isNotBlank()->item {
                DesignState("اتصال برقرار نشد","قیمت‌های به‌روز دریافت نشد. اتصال اینترنت را بررسی و دوباره تلاش کنید.",R.drawable.design_offline)
                Text(error,color=Danger,fontSize=12.sp)
                ApprovedButton("تلاش دوباره",{retry++})
                Spacer(Modifier.height(16.dp));ApprovedButton("بازگشت",onBack,secondary=true)
            }
            filtered.isEmpty()->item {
                DesignState("نتیجه‌ای پیدا نشد","نام مدل را بررسی کنید یا فیلترها را بردارید.",R.drawable.design_search_empty)
                ApprovedButton("پاک کردن جستجو و فیلترها",{query="";manufacturerFilter="همه سازنده‌ها";modelFilter="همه مدل‌ها";showFilters=false},secondary=true)
            }
            else->{
                val date=products.map {it.s("price_updated_at")}.filter {it.isNotBlank()}.maxOrNull()
                if(date!=null)item {Text("آخرین به‌روزرسانی: "+formatDateFa(date),color=ApprovedPalette.muted,fontSize=12.sp)}
                items(filtered, key = { it.s("name") }) { product ->
                    val model = product.s("name")
                    ApprovedPriceCard(product, group, onOpenPrices = { selectedModel = model }) {
                        onOrder(model, group)
                    }
                }
            }
        }
    }
    }
    products.firstOrNull { it.s("name") == selectedModel }?.let { product ->
        ProductPriceDialog(product, group, onClose = { selectedModel = null }) {
            selectedModel = null
            onOrder(product.s("name"), group)
        }
    }
    if (showFilters) PortalPageDialog("جست‌وجو و فیلتر قیمت‌ها", { showFilters = false }) {
        Column(Modifier.fillMaxWidth().padding(horizontal=20.dp).padding(bottom=24.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            DesignField("جستجوی مدل یا شرکت سازنده",query,{query=it},"مدل یا سازنده را وارد کنید",R.drawable.design_search)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("serial" to "سریال آزاد", "panel" to "پنل", "agent" to "عاملین فروش").forEach { (key, label) ->
                    FilterChip(
                        selected = group == key,
                        onClick = { group = key },
                        label = { Text(label) },
                        modifier = Modifier.weight(1f).semantics { contentDescription = "دسته قیمت " + label },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = ApprovedPalette.surface,
                            selectedContainerColor = ApprovedPalette.accent,
                            labelColor = ApprovedPalette.ink,
                            selectedLabelColor = Color.White,
                        ),
                    )
                }
            }
            DropdownField("مدل دستگاه",modelFilter,listOf("همه مدل‌ها")+products.map {it.s("name")}.distinct(),{shortProductName(it)}){modelFilter=it}
            DropdownField("شرکت سازنده",manufacturerFilter,listOf("همه سازنده‌ها")+products.map {it.s("manufacturer").ifBlank {"بدون سازنده"}}.distinct(),{it}){manufacturerFilter=it}
            ApprovedButton("نمایش نتایج",{showFilters=false})
            ApprovedButton("پاک کردن فیلترها",{query="";manufacturerFilter="همه سازنده‌ها";modelFilter="همه مدل‌ها"},secondary=true)
        }
    }
}

internal fun catalogInStock(p:JSONObject):Boolean=p.b("available")&&p.i("stock")>0

internal fun catalogPriceRows(group:String):List<Pair<String,String>> = when(group) {
    "panel"->listOf("panel_cash" to "نقد","panel_7d" to "هفت‌روزه","panel_1m" to "یک‌ماهه")
    "agent"->listOf("sales_agent" to "عامل فروش")
    else->listOf("serial_1_50" to "۱ تا ۵۰","serial_51_200" to "۵۱ تا ۲۰۰")
}

@Composable
private fun PortalProfile(entry:String,view:String,onViewChanged:(String)->Unit,api:ApiClient,me:JSONObject,onUpdated:(JSONObject)->Unit,onPhotoUpdated:(String)->Unit,onLogout:()->Unit,onProforma:()->Unit,onNavigate:(String)->Unit,onSectionChanged:(String)->Unit={},onBusyChanged:(Boolean)->Unit={},backRequest:Int=0) {
    val initial=me.obj("customer")
    val scope=rememberCoroutineScope()
    val context=LocalContext.current
    var detailOrigin by rememberSaveable {mutableStateOf("profile")}
    var photoOrigin by rememberSaveable {mutableStateOf("profile")}
    fun openProfileDetail(destination: String) {
        if (destination == "photo") photoOrigin = view else detailOrigin = view
        onViewChanged(destination)
    }
    val accountAccess = me.s("portal_access_level")
    val roleLabel = if (accountAccess.isBlank() || accountAccess == "manager") "مدیر نمایندگی" else DelegateAccess.label(accountAccess)
    var name by rememberSaveable(me.toString()){mutableStateOf(initial.s("name"))}
    var company by rememberSaveable(me.toString()){mutableStateOf(initial.s("company"))}

    val alternate = me.s("alternate_mobile")
    val postalCode = initial.s("postal_code")
    var editAttempted by rememberSaveable { mutableStateOf(false) }
    var saving by remember {mutableStateOf(false)}
    var error by remember {mutableStateOf("")}
    var saved by remember {mutableStateOf("")}
    LaunchedEffect(saving){onBusyChanged(saving)}
    DisposableEffect(Unit){onDispose{onBusyChanged(false)}}
    val photoKey="photo_uri:"+me.s("username")
    val prefs=remember(context){context.getSharedPreferences("ghadir_profile",android.content.Context.MODE_PRIVATE)}
    var photoUri by remember(me.s("username")){mutableStateOf(prefs.getString(photoKey,"")?:"")}
    fun savePhoto(uri:String){photoUri=uri;prefs.edit().putString(photoKey,uri).apply();onPhotoUpdated(uri);onViewChanged(photoOrigin)}
    fun parentView()=when(view){"edit","bank"->detailOrigin;"photo","deleted"->photoOrigin;"password"->"security";"security"->"settings";"users"->detailOrigin;else->"profile"}
    LaunchedEffect(view){onSectionChanged(when(view){
        "security"->"امنیت و حریم خصوصی";"settings"->"تنظیمات";"password"->"تغییر رمز ورود";"users"->"دسترسی کاربران";"wallet"->"کیف پول و اعتبار";"contact"->"تماس با ما"
        "edit"->"اطلاعات شخصی";"bank"->"اطلاعات بانکی (شبا)";"photo"->"تصویر پروفایل";"deleted"->"تصویر پروفایل";else->"حساب کاربری"})}
    var handledBackRequest by remember {mutableIntStateOf(backRequest)}
    LaunchedEffect(backRequest){if(backRequest!=handledBackRequest&&!saving)onViewChanged(parentView());handledBackRequest=backRequest}
    BackHandler(view!=entry){if(!saving)onViewChanged(parentView())}
    val isOverview = view == "profile"
    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp),
            contentPadding = PaddingValues(
                top = 12.dp,
                bottom = if (isOverview) 12.dp else 28.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(if (isOverview) 9.dp else 16.dp),
        ) {
            if(error.isNotBlank()&&view!="edit")item {ErrorBanner(error){error=""}}
            if(saved.isNotBlank()&&view in setOf("profile","settings"))item {DesignNotice(saved)}
            when(view) {
                "settings"->{
                    item {ProfileShortcut("امنیت حساب",Icons.Default.Lock,Orange,Modifier.fillMaxWidth(),"قفل بیومتریک و تغییر رمز ورود") {onViewChanged("security")}}
                    if (accountAccess.isBlank() || accountAccess == "manager") item {ProfileShortcut("دسترسی کاربران",Icons.Default.Groups,Orange,Modifier.fillMaxWidth(),"ایجاد و تغییر دسترسی کاربران") {openProfileDetail("users")}}
                }
                "security"->{
                    item {GhadirButton("تغییر رمز ورود",{onViewChanged("password")},secondary=true)}
                    item {BiometricPreference(me.s("username"))}
                    item {Text("نسخه "+BuildConfig.VERSION_NAME,color=Muted,fontSize=12.sp)}
                }
                "password"->{item {AccountPasswordForm(api,me.s("username"),onChanged={saved="رمز ورود با موفقیت تغییر کرد.";onViewChanged("settings")},onBusyChanged={saving=it})}}
                "users"-> item { AccountUsersForm(api, onBusyChanged={saving=it}) }
                "wallet" -> item { CustomerWallet(api, onEditBank={openProfileDetail("bank")}) }
                "contact" -> { item { SupportMessengerActions() }; item { PortalPrivacyLink() } }
                "bank" -> item { AccountBankForm(api, onBusyChanged={saving=it}) }
                "edit"->{
                    item {
                        ProfileIdentityCard(name, roleLabel, initial.s("code"), onPhotoClick = { openProfileDetail("photo") }, photoActionIcon = Icons.Default.PhotoCamera) {
                            ProfilePhoto(photoUri, 72.dp, avatar = true)
                        }
                    }
                    item {DesignField("نام و نام خانوادگی",name,{name=it;saved="";error=""},
                        pill=true, fieldGlyph=Icons.Default.PersonOutline, fieldError=if(editAttempted&&name.trim().length<3)"نام و نام خانوادگی را کامل وارد کنید." else "")}
                    item {DesignField("نام شرکت / فروشگاه",company,{company=it;saved=""}, pill=true, fieldGlyph=Icons.Default.Storefront)}
                    item {DesignField("شماره همراه",faDigits(me.s("username")),{},enabled=false, pill=true, fieldGlyph=Icons.Default.PhoneAndroid)}
                    if (initial.s("national_id").isNotBlank()) {
                        item { DesignField("کد ملی", faDigits(initial.s("national_id")), {}, enabled = false, pill=true, fieldGlyph=Icons.Default.Badge) }
                    }
                    item { DesignField("نقش کاربری", roleLabel, {}, enabled = false, pill=true, fieldGlyph=Icons.Default.Groups) }
                    if(error.isNotBlank()) item { Text(error,color=Danger) }
                    item {ProfileSaveButton(if(saving)"در حال ذخیره…" else "ذخیره تغییرات",{
                        editAttempted=true
                        if(name.trim().length<3)return@ProfileSaveButton
                        scope.launch {
                            saving=true;error="";saved=""
                            try {
                                val body=JSONObject().put("name",name.trim()).put("company",company.trim()).put("province",initial.s("province"))
                                    .put("city",initial.s("city")).put("address",initial.s("address")).put("postal_code",postalCode).put("alternate_mobile",alternate)
                                val result=api.post("/api/profile/update",body) as JSONObject
                                onUpdated(result);onViewChanged(detailOrigin);saved="اطلاعات پروفایل با موفقیت به‌روزرسانی شد."
                            }catch(e:kotlinx.coroutines.CancellationException){throw e}
                            catch(e:Exception){error=e.message?:"ذخیره پروفایل ناموفق بود"}finally{saving=false}
                        }
                    },enabled=!saving)}

                }
                "photo"->{
                    item {Column(Modifier.fillMaxWidth().padding(top=28.dp,bottom=28.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(16.dp)){
                        ProfilePhoto(photoUri,112.dp);Text(name,color=Ink,fontSize=20.sp,fontWeight=FontWeight.Bold)
                    }}
                    item {DesignNotice("انتخاب تصویر\n\nاز دوربین یا گالری عکس انتخاب کنید. در صورت حذف، لوگوی اصلی شرکت نمایش داده می‌شود.")}
                    item {ImageUploadButton { uris -> uris.firstOrNull()?.let {savePhoto(it.toString())} }}
                    item {GhadirButton("حذف عکس و بازگشت به لوگو",{
                        photoUri="";prefs.edit().remove(photoKey).apply();onPhotoUpdated("");onViewChanged("deleted")
                    },secondary=true,enabled=photoUri.isNotBlank())}
                    item {GhadirButton("انصراف",{onViewChanged(photoOrigin)},secondary=true)}
                }
                "deleted"->{
                    item {GlassSurface {Column(Modifier.fillMaxWidth().padding(40.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(20.dp)){
                        ProfilePhoto("",112.dp);Text(name,color=Ink,fontSize=24.sp,fontWeight=FontWeight.Bold);Text(company,color=Muted,fontSize=13.sp)
                    }}}
                    item {Surface(color=if(AppAppearance.dark)Color(0xFF16382D) else Color(0xFFE9F6EF),shape=RoundedCornerShape(24.dp),border=BorderStroke(1.dp,Border)){
                        Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                            Text("عکس شخصی حذف شد",color=Ink,fontWeight=FontWeight.Bold)
                            Text("تصویر پیش‌فرض حساب، لوگوی شرکت خواهد بود.",color=Ink,fontSize=12.sp)
                        }
                    }}
                    item {GhadirButton("انتخاب عکس جدید",{onViewChanged("photo")},secondary=true)}
                    item {GhadirButton("بازگشت به پروفایل",{onViewChanged(photoOrigin)},secondary=true)}
                }
                else->{
                    val blue = Color(0xFF1769CC)
                    val violet = SettlementEditor.Deposit.paymentAccent
                    val green = SettlementEditor.Wallet.paymentAccent
                    item {
                        ProfileIdentityCard(name.ifBlank { me.s("username") }, roleLabel, initial.s("code"),
                            onPhotoClick = { openProfileDetail("photo") }) { ProfilePhoto(photoUri, 64.dp, avatar = true) }
                    }
                    item { ProfileShortcut("مدیریت حساب کاربری", Icons.Default.PersonOutline, blue, Modifier.fillMaxWidth(),"ویرایش اطلاعات کاربری") { openProfileDetail("edit") } }
                    if(accountAccess.isBlank() || accountAccess=="manager") item { ProfileShortcut("دسترسی کاربران",Icons.Default.Groups,blue,Modifier.fillMaxWidth(),"ایجاد و تغییر دسترسی کاربران"){openProfileDetail("users")} }
                    item { ProfileShortcut("آدرس‌های من",Icons.Default.LocationOn,green,Modifier.fillMaxWidth(),"افزودن و حذف آدرس"){onNavigate("addresses")} }
                    item { ProfileShortcut("مدیریت اطلاعات حساب بانکی (شبا)", Icons.Default.CreditCard, violet, Modifier.fillMaxWidth()) { openProfileDetail("bank") } }
                }
            }
        }

    }
}
@Composable
private fun ProfilePhoto(uri: String, size: androidx.compose.ui.unit.Dp = 80.dp, avatar: Boolean = false) {
    val context = LocalContext.current
    val bitmap = remember(uri) {
        if (uri.isBlank()) null else try {
            val opts=BitmapFactory.Options().apply{inJustDecodeBounds=true}
            context.contentResolver.openInputStream(Uri.parse(uri))?.use {BitmapFactory.decodeStream(it,null,opts)}
            opts.inJustDecodeBounds=false;opts.inSampleSize=1
            while(opts.outWidth/opts.inSampleSize>512||opts.outHeight/opts.inSampleSize>512)opts.inSampleSize*=2
            context.contentResolver.openInputStream(Uri.parse(uri))?.use { BitmapFactory.decodeStream(it,null,opts) }
        } catch (_: Exception) { null }
    }
    Surface(
        shape = if (avatar) CircleShape else RoundedCornerShape(16.dp),
        color = AppSurface,
        modifier = Modifier.size(size),
        border = if (avatar) BorderStroke(2.dp, AppSurface) else null,
    ) {
        if (bitmap != null) {
            Image(bitmap = bitmap.asImageBitmap(), contentDescription = "عکس پروفایل", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else if (avatar) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.background(AppSecondary)) {
                Icon(Icons.Default.Person, null, tint = Ink, modifier = Modifier.size(size * .62f))
            }
        } else {
            Image(
                painter = painterResource(R.drawable.brand_logo),
                contentDescription = "لوگوی قدیر پرداخت",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp))
            )
        }
    }
}

@Composable
private fun ProfileEditField(title: String, value: String, onValueChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = onValueChange, modifier = Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(title) }, shape = RoundedCornerShape(17.dp),
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Orange, unfocusedBorderColor = Border, focusedContainerColor = AppSurface, unfocusedContainerColor = AppSurface)
    )
}
