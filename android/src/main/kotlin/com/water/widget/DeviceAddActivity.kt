package com.water.widget

import com.water.widget.ui.ArchiveNativeHeader

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.g00fy2.quickie.QRResult
import io.github.g00fy2.quickie.ScanCustomCode
import io.github.g00fy2.quickie.config.BarcodeFormat
import io.github.g00fy2.quickie.config.ScannerConfig
import com.water.widget.ui.WaterTheme
import com.water.widget.ui.WaterShapeTokens

class DeviceAddActivity : ComponentActivity() {
    private val initialNfcDeviceId by lazy {
        intent.getStringExtra(EXTRA_INITIAL_NFC_DEVICE_ID)?.let(DeviceIdParser::fromNfc)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        UI.applySystemBarAppearance(this, ThemeSettings.isDark(this))
        val nfcAvailable = packageManager.hasSystemFeature(PackageManager.FEATURE_NFC) &&
            AccountStore.getCurrent(this)?.hasAppToken() == true
        setContent {
            WaterTheme(mode = ThemeSettings.mode(this)) {
                DeviceAddScreen(
                    onSave = ::saveDevice,
                    onBack = { finish() },
                    initialDeviceId = initialNfcDeviceId.orEmpty(),
                    nfcAvailable = nfcAvailable
                )
            }
        }
    }

    private fun saveDevice(deviceId: String) {
        val account = AccountStore.getCurrent(this)
        if (account == null) {
            toast("请先登录账户后再添加设备")
            return
        }
        if (initialNfcDeviceId != null && !account.hasAppToken()) {
            toast("请先完成用水登录")
            return
        }
        val normalized = DeviceIdParser.normalize(deviceId)
        if (normalized.isBlank()) {
            toast("请输入有效的设备编号")
            return
        }
        account.selectDevice(normalized)
        AccountStore.updateCurrent(this, account)
        toast("设备已保存")
        setResult(RESULT_OK)
        if (initialNfcDeviceId != null) {
            startActivity(
                Intent(this, ConfigActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
        }
        finish()
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    companion object {
        private const val EXTRA_INITIAL_NFC_DEVICE_ID = "initial_nfc_device_id"

        internal fun nfcIntent(context: Context, deviceId: String): Intent =
            Intent(context, DeviceAddActivity::class.java).putExtra(EXTRA_INITIAL_NFC_DEVICE_ID, deviceId)
    }
}

private fun scannerConfig(): ScannerConfig = ScannerConfig.build {
    // 仅启用 QR Code，减少无关格式分析，提升低对比度设备屏幕的识别速度。
    setBarcodeFormats(listOf(BarcodeFormat.QR_CODE))
    setOverlayStringRes(R.string.scan_device_qr_hint)
    setOverlayDrawableRes(R.drawable.ic_scan_device)
    setHapticSuccessFeedback(true)
    setShowTorchToggle(true)
    setShowCloseButton(true)
    setKeepScreenOn(true)
    setColors(
        buttonTint = AndroidColor.WHITE,
        buttonBackground = AndroidColor.rgb(32, 32, 32),
        frameHighlighted = AndroidColor.rgb(255, 195, 106),
        frame = AndroidColor.rgb(118, 216, 255),
        topIcon = AndroidColor.WHITE,
        topText = AndroidColor.WHITE
    )
}

@Composable
internal fun DeviceAddScreen(
    onSave: (String) -> Unit,
    onBack: () -> Unit,
    initialDeviceId: String = "",
    nfcAvailable: Boolean = false
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var deviceId by rememberSaveable { mutableStateOf(initialDeviceId) }
    val nfcScanner = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.getStringExtra(NfcReaderActivity.RESULT_DEVICE_ID)
                ?.let(DeviceIdParser::fromNfc)
                ?.let { deviceId = it }
        }
    }
    val scanner = rememberLauncherForActivityResult(ScanCustomCode()) { result ->
        when (result) {
            is QRResult.QRSuccess -> {
                val rawValue = result.content.rawValue.orEmpty()
                val normalized = DeviceIdParser.normalize(rawValue)
                if (normalized.isNotBlank()) {
                    deviceId = normalized
                } else {
                    Toast.makeText(context, "二维码中未找到有效设备编号", Toast.LENGTH_LONG).show()
                }
            }

            is QRResult.QRError -> Toast.makeText(
                context,
                "扫码失败：${result.exception.localizedMessage ?: "请调整距离和屏幕亮度后重试"}",
                Toast.LENGTH_LONG
            ).show()

            QRResult.QRMissingPermission -> Toast.makeText(
                context,
                "需要相机权限才能扫码，可改为手动输入设备编号",
                Toast.LENGTH_LONG
            ).show()

            QRResult.QRUserCanceled -> Unit
        }
    }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            scanner.launch(scannerConfig())
        } else {
            Toast.makeText(context, "需要相机权限才能扫码，可改为手动输入设备编号", Toast.LENGTH_LONG).show()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        DeviceAddHero(onBack)

        DeviceAddCard {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("设备编号", fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
                OutlinedTextField(
                    value = deviceId,
                    onValueChange = { deviceId = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("设备编号 / 二维码内容") },
                    supportingText = { Text("保存后设为控制中心默认设备") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                    )
                )
                OutlinedButton(
                    onClick = {
                        if (context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                            scanner.launch(scannerConfig())
                        } else {
                            cameraPermission.launch(Manifest.permission.CAMERA)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = WaterShapeTokens.compact
                ) {
                    Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(20.dp))
                    Text("扫码添加", modifier = Modifier.padding(start = 8.dp))
                }
                if (nfcAvailable) {
                    OutlinedButton(
                        onClick = { nfcScanner.launch(Intent(context, NfcReaderActivity::class.java)) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = WaterShapeTokens.compact
                    ) {
                        Text("扫描 NFC 标签")
                    }
                }
            }
        }

        Button(onClick = { onSave(deviceId) }, modifier = Modifier.fillMaxWidth(), shape = WaterShapeTokens.compact) {
            Text("保存设备")
        }
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth(), shape = WaterShapeTokens.compact) {
            Text("取消")
        }
    }
}

@Composable
private fun DeviceAddHero(onBack: () -> Unit) {
    ArchiveNativeHeader("添加设备", onBack, "DEVICE / REGISTER", detail = "扫描二维码或填写设备编号")
}

@Composable
private fun DeviceAddCard(content: @Composable () -> Unit) {
    Card(
        shape = WaterShapeTokens.card,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.62f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(18.dp)) { content() }
    }
}
