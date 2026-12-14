package com.cutcraft.billing

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.cutcraft.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.ceil

data class ProEntitlementState(
    val isPermanentPro: Boolean = false,
    val tempPassExpiresAtMs: Long = 0L,
    val formattedPrice: String = "3,99 €",
    val isStoreReady: Boolean = false,
    val isPurchasing: Boolean = false,
    val debugOverrideActive: Boolean = false,
    val lastMessage: String? = null
) {
    val isTempPassActive: Boolean
        get() = tempPassExpiresAtMs > System.currentTimeMillis()

    val remainingPassHours: Int
        get() {
            val remainingMs = (tempPassExpiresAtMs - System.currentTimeMillis()).coerceAtLeast(0L)
            return ceil(remainingMs / 3_600_000.0).toInt().coerceAtLeast(1)
        }

    val isPro: Boolean
        get() = isPermanentPro || isTempPassActive || debugOverrideActive
}

/**
 * Hybrid Freemium Monetization Manager for CutCraft:
 * - Free tier: Unlimited offline AI cutouts + Standard PNG export (up to 1080px).
 * - Rewarded 24h Pro Pass: Watch 1 short video ad -> unlocks Ultra HD, WebP, SVG vector export & studio effects for 24h.
 * - Permanent Pro Unlock: One-time Google Play Billing v8 in-app purchase -> lifetime ad-free Pro.
 */
class BillingProManager(context: Context) : PurchasesUpdatedListener {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private var productDetails: ProductDetails? = null

    private val _state = MutableStateFlow(
        ProEntitlementState(
            isPermanentPro = prefs.getBoolean(KEY_IS_PRO, false),
            tempPassExpiresAtMs = prefs.getLong(KEY_PASS_EXPIRES_MS, 0L),
            debugOverrideActive = BuildConfig.DEBUG && prefs.getBoolean(KEY_DEBUG_PRO, false)
        )
    )
    val state: StateFlow<ProEntitlementState> = _state.asStateFlow()

    private val billingClient: BillingClient = BillingClient.newBuilder(appContext)
        .setListener(this)
        .enablePendingPurchases(
            PendingPurchasesParams.newBuilder()
                .enableOneTimeProducts()
                .build()
        )
        .build()

    fun startConnection() {
        if (billingClient.isReady) {
            queryProductAndPurchases()
            return
        }
        billingClient.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                    queryProductAndPurchases()
                }
            }

            override fun onBillingServiceDisconnected() {
                _state.update { it.copy(isStoreReady = false) }
            }
        })
    }

    private fun queryProductAndPurchases() {
        val product = QueryProductDetailsParams.Product.newBuilder()
            .setProductId(PRO_PRODUCT_ID)
            .setProductType(BillingClient.ProductType.INAPP)
            .build()

        val detailsParams = QueryProductDetailsParams.newBuilder()
            .setProductList(listOf(product))
            .build()

        billingClient.queryProductDetailsAsync(detailsParams) { result, queryResult ->
            val detailsList = queryResult.productDetailsList
            if (result.responseCode == BillingClient.BillingResponseCode.OK && detailsList.isNotEmpty()) {
                val item = detailsList.first()
                productDetails = item
                val price = item.oneTimePurchaseOfferDetails?.formattedPrice ?: "3,99 €"
                _state.update { it.copy(formattedPrice = price, isStoreReady = true) }
            }
        }

        restorePurchases(silent = true)
    }

    fun restorePurchases(silent: Boolean = false) {
        if (!billingClient.isReady) {
            if (!silent) {
                _state.update { it.copy(lastMessage = "Google Play unavailable") }
            }
            return
        }

        val params = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.INAPP)
            .build()

        billingClient.queryPurchasesAsync(params) { result, purchases ->
            if (result.responseCode != BillingClient.BillingResponseCode.OK) return@queryPurchasesAsync

            val proPurchase = purchases.firstOrNull {
                it.products.contains(PRO_PRODUCT_ID) && it.purchaseState == Purchase.PurchaseState.PURCHASED
            }
            if (proPurchase != null) {
                acknowledgeIfNeeded(proPurchase)
                persistPermanentPro(true)
                if (!silent) {
                    _state.update { it.copy(lastMessage = "CutCraft Pro restored!") }
                }
            } else {
                persistPermanentPro(false)
                if (!silent) {
                    _state.update { it.copy(lastMessage = "No previous Pro purchase found.") }
                }
            }
        }
    }

    fun grant24HourFreePass(successMessage: String) {
        val expiresAt = System.currentTimeMillis() + PASS_DURATION_MS
        prefs.edit().putLong(KEY_PASS_EXPIRES_MS, expiresAt).apply()
        _state.update {
            it.copy(
                tempPassExpiresAtMs = expiresAt,
                lastMessage = successMessage
            )
        }
    }

    fun launchPurchaseFlow(activity: Activity) {
        val details = productDetails
        if (!billingClient.isReady || details == null) {
            _state.update {
                it.copy(lastMessage = "Play Console product pending ($PRO_PRODUCT_ID)")
            }
            return
        }

        val offerParams = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(details)
            .build()

        val flowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(offerParams))
            .build()

        _state.update { it.copy(isPurchasing = true, lastMessage = null) }
        val result = billingClient.launchBillingFlow(activity, flowParams)
        if (result.responseCode != BillingClient.BillingResponseCode.OK) {
            _state.update {
                it.copy(isPurchasing = false, lastMessage = result.debugMessage)
            }
        }
    }

    override fun onPurchasesUpdated(result: BillingResult, purchases: MutableList<Purchase>?) {
        _state.update { it.copy(isPurchasing = false) }
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                purchases?.forEach { purchase ->
                    if (
                        purchase.products.contains(PRO_PRODUCT_ID) &&
                        purchase.purchaseState == Purchase.PurchaseState.PURCHASED
                    ) {
                        acknowledgeIfNeeded(purchase)
                        persistPermanentPro(true)
                        _state.update { it.copy(lastMessage = "CutCraft Pro unlocked!") }
                    }
                }
            }

            BillingClient.BillingResponseCode.USER_CANCELED -> Unit
            else -> _state.update { it.copy(lastMessage = result.debugMessage) }
        }
    }

    private fun acknowledgeIfNeeded(purchase: Purchase) {
        if (purchase.isAcknowledged) return
        val ackParams = AcknowledgePurchaseParams.newBuilder()
            .setPurchaseToken(purchase.purchaseToken)
            .build()
        billingClient.acknowledgePurchase(ackParams) { }
    }

    private fun persistPermanentPro(purchased: Boolean) {
        prefs.edit().putBoolean(KEY_IS_PRO, purchased).apply()
        _state.update { it.copy(isPermanentPro = purchased) }
    }

    fun setDebugProOverride(enabled: Boolean) {
        if (!BuildConfig.DEBUG) return
        prefs.edit().putBoolean(KEY_DEBUG_PRO, enabled).apply()
        if (!enabled) {
            prefs.edit().putLong(KEY_PASS_EXPIRES_MS, 0L).apply()
        }
        _state.update {
            it.copy(
                debugOverrideActive = enabled,
                tempPassExpiresAtMs = if (enabled) it.tempPassExpiresAtMs else 0L
            )
        }
    }

    fun clearMessage() {
        _state.update { it.copy(lastMessage = null) }
    }

    fun close() {
        billingClient.endConnection()
    }

    companion object {
        const val PRO_PRODUCT_ID = "cutcraft_pro_unlock"
        private const val PASS_DURATION_MS = 24L * 60L * 60L * 1000L
        private const val PREFS_NAME = "cutcraft_billing"
        private const val KEY_IS_PRO = "is_pro_purchased"
        private const val KEY_PASS_EXPIRES_MS = "pro_pass_expires_ms"
        private const val KEY_DEBUG_PRO = "debug_pro_override"
    }
}
