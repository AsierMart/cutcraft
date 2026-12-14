package com.cutcraft

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import com.cutcraft.billing.BillingProManager
import com.cutcraft.billing.InterstitialAdManager
import com.cutcraft.billing.RewardedAdManager
import com.cutcraft.ui.CutCraftScreen
import com.cutcraft.ui.theme.CutCraftTheme
import java.io.File

class MainActivity : ComponentActivity() {

    private lateinit var billingManager: BillingProManager
    private lateinit var adManager: RewardedAdManager
    private lateinit var interstitialManager: InterstitialAdManager

    private var pendingImageUri by mutableStateOf<Uri?>(null)
    private var pendingCameraFileUri: Uri? = null

    private val pickMediaLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            pendingImageUri = uri
        }
    }

    private val takePictureLauncher = registerForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        if (success) {
            pendingImageUri = pendingCameraFileUri
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        billingManager = BillingProManager(applicationContext).apply {
            startConnection()
        }
        adManager = RewardedAdManager(applicationContext).apply {
            initializeAndPreload()
        }
        interstitialManager = InterstitialAdManager(applicationContext).apply {
            preloadAd()
        }

        handleShareIntent(intent)

        setContent {
            CutCraftTheme {
                CutCraftScreen(
                    incomingImageUri = pendingImageUri,
                    onIncomingImageConsumed = { pendingImageUri = null },
                    onRequestPickGallery = {
                        pickMediaLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    onRequestTakePhoto = { launchSystemCameraCapture() },
                    billingManager = billingManager,
                    adManager = adManager,
                    interstitialManager = interstitialManager
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShareIntent(intent)
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        if (intent.type?.startsWith("image/") != true) return
        val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        if (uri != null) {
            pendingImageUri = uri
        }
    }

    private fun launchSystemCameraCapture() {
        val dir = File(cacheDir, "captures").apply { mkdirs() }
        val photoFile = File(dir, "capture_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(
            this,
            "${packageName}.fileprovider",
            photoFile
        )
        pendingCameraFileUri = uri
        takePictureLauncher.launch(uri)
    }

    override fun onDestroy() {
        if (::billingManager.isInitialized) {
            billingManager.close()
        }
        super.onDestroy()
    }
}
