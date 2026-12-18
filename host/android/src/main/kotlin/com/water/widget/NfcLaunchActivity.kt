package com.water.widget

import android.content.Intent
import com.water.widget.wplug.WplugOfficial
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import com.water.widget.ui.StarNativeHeader
import com.water.widget.ui.WaterTheme

/** System NFC dispatch and manually associated web links can only open the confirmation form. */
class NfcLaunchActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!WplugOfficial.enabled(this, WplugOfficial.WATER)) {
            startActivity(Intent(this, ConfigActivity::class.java))
            finish()
            return
        }
        val deviceId = runCatching {
            when (intent.action) {
                Intent.ACTION_VIEW -> intent.dataString?.let(DeviceIdParser::fromNfc)
                NfcAdapter.ACTION_NDEF_DISCOVERED -> {
                    val messages = intent.getParcelableArrayExtra(
                        NfcAdapter.EXTRA_NDEF_MESSAGES, NdefMessage::class.java
                    )
                    messages?.firstNotNullOfOrNull { it.deviceId() }
                        ?: intent.dataString?.let(DeviceIdParser::fromNfc)
                }
                else -> null
            }
        }.getOrNull()
        if (deviceId == null) {
            Toast.makeText(this, "标签里没有有效的设备编号", Toast.LENGTH_SHORT).show()
        } else if (AccountStore.getCurrent(this)?.hasAppToken() != true) {
            Toast.makeText(this, "请先完成用水登录", Toast.LENGTH_SHORT).show()
        } else {
            startActivity(DeviceAddActivity.nfcIntent(this, deviceId))
        }
        finish()
    }
}

/** Explicit in-app scanning also works for web tags that Android routes to the browser. */
class NfcReaderActivity : ComponentActivity() {
    private var adapter: NfcAdapter? = null
    private var reading = false
    private var message by mutableStateOf("把手机靠近设备的 NFC 标签。")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        adapter = NfcAdapter.getDefaultAdapter(this)
        UI.applySystemBarAppearance(this, ThemeSettings.isDark(this))
        setContent {
            WaterTheme(mode = ThemeSettings.mode(this)) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(
                        modifier = Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        StarNativeHeader("扫描 NFC 标签", onBack = ::finish)
                        Surface(shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.secondaryContainer) {
                            Text(message, modifier = Modifier.padding(16.dp),
                                color = MaterialTheme.colorScheme.onSecondaryContainer)
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val nfc = adapter
        if (nfc == null || !nfc.isEnabled) {
            message = if (nfc == null) "此设备不支持 NFC。" else "请打开系统 NFC 开关，再返回此页面。"
            return
        }

        message = "把手机靠近设备的 NFC 标签。"
        reading = runCatching {
            nfc.enableReaderMode(
                this,
                ::readTag,
                NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
                    NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V,
                null
            )
        }.isSuccess
        if (!reading) message = "无法启动 NFC 扫描，请返回后重试。"
    }

    override fun onPause() {
        if (reading) runCatching { adapter?.disableReaderMode(this) }
        reading = false
        super.onPause()
    }

    private fun readTag(tag: Tag) {
        val id = runCatching { Ndef.get(tag)?.cachedNdefMessage?.deviceId() }.getOrNull()
        runOnUiThread {
            if (!reading || isFinishing || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                return@runOnUiThread
            }
            if (id == null) {
                message = "该标签没有有效的设备编号，请扫描设备上的标签。"
                return@runOnUiThread
            }
            setResult(RESULT_OK, Intent().putExtra(RESULT_DEVICE_ID, id))
            finish()
        }
    }

    companion object {
        const val RESULT_DEVICE_ID = "device_id"
    }
}

private fun NdefMessage.deviceId(): String? =
    records.firstNotNullOfOrNull { record -> record.readText()?.let(DeviceIdParser::fromNfc) }

private fun NdefRecord.readText(): String? {
    toUri()?.let { return it.toString() }
    if (tnf != NdefRecord.TNF_WELL_KNOWN || !type.contentEquals(NdefRecord.RTD_TEXT)) return null
    val bytes = payload
    if (bytes.isEmpty()) return null
    val status = bytes[0].toInt()
    val offset = 1 + (status and 0x3F)
    if (offset >= bytes.size) return null
    val charset = if (status and 0x80 != 0) Charsets.UTF_16 else Charsets.UTF_8
    return String(bytes, offset, bytes.size - offset, charset)
}
