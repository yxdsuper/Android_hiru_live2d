package com.zx.hiru.ui.settings

import android.annotation.SuppressLint
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.zx.hiru.R
import com.zx.hiru.MainActivity
import com.zx.hiru.cache.CacheManager
import com.zx.hiru.config.AppConfig
import com.zx.hiru.config.RuntimeApiConfig
import com.zx.live2d.LAppLive2DManager
import kotlinx.coroutines.launch
import org.koin.androidx.viewmodel.ext.android.viewModel

/**
 * 设置页面
 */
class SettingsActivity : AppCompatActivity() {

    private val viewModel: SettingsViewModel by viewModel()

    private lateinit var etAiBaseUrl: EditText
    private lateinit var etAiApiKey: EditText
    private lateinit var etAiModel: EditText
    private lateinit var etAiTimeout: EditText
    private lateinit var etAiSystemPrompt: EditText

    private lateinit var rgAsrEngine: RadioGroup
    private lateinit var llAsrOnlineConfig: LinearLayout
    private lateinit var etAsrAppId: EditText
    private lateinit var etAsrToken: EditText
    private lateinit var etAsrAddress: EditText
    private lateinit var etAsrUri: EditText
    private lateinit var etAsrResourceId: EditText

    private lateinit var etTtsAppId: EditText
    private lateinit var etTtsToken: EditText
    private lateinit var etTtsAddress: EditText
    private lateinit var etTtsUri: EditText
    private lateinit var etTtsResourceId: EditText

    private lateinit var rgLive2dModel: RadioGroup
    private var modelDirList: List<String> = emptyList()

    private var isMandatory: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        setupWhiteStatusBar()
        isMandatory = intent.getBooleanExtra(EXTRA_MANDATORY, false)
        initViews()

        lifecycleScope.launch {
            viewModel.uiState.collect { state ->
                state.config?.let { config ->
                    updateUiFromConfig(config)
                }
                if (state.saved) {
                    AppConfig.refreshConfig()
                    Toast.makeText(this@SettingsActivity, "配置已保存", Toast.LENGTH_SHORT).show()
                    setResult(RESULT_OK)
                    finish()
                }
                state.error?.let { error ->
                    Toast.makeText(this@SettingsActivity, error, Toast.LENGTH_LONG).show()
                }
            }
        }

        findViewById<TextView>(R.id.btn_save).setOnClickListener {
            saveConfig()
        }
        findViewById<ImageView>(R.id.iv_back).setOnClickListener {
            if (checkInput()) {
                finish()
            }
        }
    }

    @Deprecated("This method has been deprecated in favor of using the\n      {@link OnBackPressedDispatcher} via {@link #getOnBackPressedDispatcher()}.")
    @SuppressLint("GestureBackNavigation")
    override fun onBackPressed() {
        if (isMandatory) {
            Toast.makeText(this, "请先完成配置", Toast.LENGTH_SHORT).show()
            return
        }
        super.onBackPressed()
    }

    private fun initViews() {
        etAiBaseUrl = findViewById(R.id.et_ai_base_url)
        etAiApiKey = findViewById(R.id.et_ai_api_key)
        etAiModel = findViewById(R.id.et_ai_model)
        etAiTimeout = findViewById(R.id.et_ai_timeout)
        etAiSystemPrompt = findViewById(R.id.et_ai_system_prompt)

        rgAsrEngine = findViewById(R.id.rg_asr_engine)
        llAsrOnlineConfig = findViewById(R.id.ll_asr_online_config)
        etAsrAppId = findViewById(R.id.et_asr_app_id)
        etAsrToken = findViewById(R.id.et_asr_token)
        etAsrAddress = findViewById(R.id.et_asr_address)
        etAsrUri = findViewById(R.id.et_asr_uri)
        etAsrResourceId = findViewById(R.id.et_asr_resource_id)

        etTtsAppId = findViewById(R.id.et_tts_app_id)
        etTtsToken = findViewById(R.id.et_tts_token)
        etTtsAddress = findViewById(R.id.et_tts_address)
        etTtsUri = findViewById(R.id.et_tts_uri)
        etTtsResourceId = findViewById(R.id.et_tts_resource_id)

        rgAsrEngine.setOnCheckedChangeListener { _, _ ->
            updateAsrOnlineConfigVisibility(currentAsrEngine())
        }

        rgLive2dModel = findViewById(R.id.rg_live2d_model)
        setupLive2DModelOptions()
    }

    /**
     * 填充 Live2D 模型选项，并勾选当前保存的模型
     */
    private fun setupLive2DModelOptions() {
        modelDirList = try {
            LAppLive2DManager.getInstance().modelDirList
        } catch (e: Exception) {
            emptyList()
        }

        rgLive2dModel.removeAllViews()
        if (modelDirList.isEmpty()) {
            val tv = TextView(this).apply {
                text = "未找到可用模型"
                textSize = 14f
                setTextColor(Color.parseColor("#999999"))
            }
            rgLive2dModel.addView(tv)
            return
        }

        modelDirList.forEachIndexed { index, name ->
            val rb = RadioButton(this).apply {
                id = View.generateViewId()
                text = name
                textSize = 15f
                tag = index
            }
            rgLive2dModel.addView(rb)
        }

        val savedIndex = CacheManager.getUserInfo(MainActivity.KEY_LIVE2D_MODEL_INDEX, 0)
            .coerceIn(0, modelDirList.size - 1)
        (rgLive2dModel.getChildAt(savedIndex) as? RadioButton)?.isChecked = true
    }

    /**
     * 当前选中的模型索引
     */
    private fun currentModelIndex(): Int {
        val checkedId = rgLive2dModel.checkedRadioButtonId
        if (checkedId == View.NO_ID) return -1
        return (rgLive2dModel.findViewById<RadioButton>(checkedId)?.tag as? Int) ?: -1
    }

    private fun setupWhiteStatusBar() {
        window.statusBarColor = Color.WHITE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        }
    }

    private fun updateUiFromConfig(config: RuntimeApiConfig) {
        etAiBaseUrl.setText(config.ai.baseUrl)
        etAiApiKey.setText(config.ai.apiKey)
        etAiModel.setText(config.ai.model)
        etAiTimeout.setText(config.ai.timeoutMs)
        etAiSystemPrompt.setText(config.ai.systemPrompt)

        rgAsrEngine.check(if (config.asrEngine == "online") R.id.rb_asr_online else R.id.rb_asr_local)
        updateAsrOnlineConfigVisibility(config.asrEngine)
        etAsrAppId.setText(config.asr.appId)
        etAsrToken.setText(config.asr.token)
        etAsrAddress.setText(config.asr.address)
        etAsrUri.setText(config.asr.uri)
        etAsrResourceId.setText(config.asr.resourceId)

        etTtsAppId.setText(config.tts.appId)
        etTtsToken.setText(config.tts.token)
        etTtsAddress.setText(config.tts.address)
        etTtsUri.setText(config.tts.uri)
        etTtsResourceId.setText(config.tts.resourceId)
    }

    private fun buildConfigFromUi(): RuntimeApiConfig {
        return RuntimeApiConfig(
            asrEngine = currentAsrEngine(),
            ai = RuntimeApiConfig.Ai(
                baseUrl = etAiBaseUrl.text?.toString()?.trim() ?: "",
                apiKey = etAiApiKey.text?.toString()?.trim() ?: "",
                model = etAiModel.text?.toString()?.trim() ?: "",
                timeoutMs = etAiTimeout.text?.toString()?.trim() ?: "",
                systemPrompt = etAiSystemPrompt.text?.toString()?.trim() ?: ""
            ),
            asr = RuntimeApiConfig.Asr(
                appId = etAsrAppId.text?.toString()?.trim() ?: "",
                token = etAsrToken.text?.toString()?.trim() ?: "",
                address = etAsrAddress.text?.toString()?.trim() ?: "",
                uri = etAsrUri.text?.toString()?.trim() ?: "",
                resourceId = etAsrResourceId.text?.toString()?.trim() ?: ""
            ),
            tts = RuntimeApiConfig.Tts(
                appId = etTtsAppId.text?.toString()?.trim() ?: "",
                token = etTtsToken.text?.toString()?.trim() ?: "",
                address = etTtsAddress.text?.toString()?.trim() ?: "",
                uri = etTtsUri.text?.toString()?.trim() ?: "",
                resourceId = etTtsResourceId.text?.toString()?.trim() ?: ""
            )
        )
    }

    private fun currentAsrEngine(): String {
        return if (rgAsrEngine.checkedRadioButtonId == R.id.rb_asr_online) "online" else "local"
    }

    private fun updateAsrOnlineConfigVisibility(engine: String) {
        llAsrOnlineConfig.visibility = if (engine == "online") View.VISIBLE else View.GONE
    }

    private fun saveConfig() {
        if (!checkInput()) {
            return
        }
        // 持久化 Live2D 模型选择
        val modelIndex = currentModelIndex()
        if (modelIndex >= 0) {
            CacheManager.saveUserInfo(MainActivity.KEY_LIVE2D_MODEL_INDEX, modelIndex)
        }
        viewModel.saveConfig(buildConfigFromUi())
    }

    private fun checkInput(): Boolean {
        val missingFields = mutableListOf<String>()

        val aiBaseUrl = etAiBaseUrl.text?.toString()?.trim() ?: ""
        val aiApiKey = etAiApiKey.text?.toString()?.trim() ?: ""
        val aiModel = etAiModel.text?.toString()?.trim() ?: ""
        val asrAppId = etAsrAppId.text?.toString()?.trim() ?: ""
        val asrToken = etAsrToken.text?.toString()?.trim() ?: ""
        val asrAddress = etAsrAddress.text?.toString()?.trim() ?: ""
        val asrUri = etAsrUri.text?.toString()?.trim() ?: ""
        val asrResourceId = etAsrResourceId.text?.toString()?.trim() ?: ""
        val ttsAppId = etTtsAppId.text?.toString()?.trim() ?: ""
        val ttsToken = etTtsToken.text?.toString()?.trim() ?: ""
        val ttsAddress = etTtsAddress.text?.toString()?.trim() ?: ""
        val ttsUri = etTtsUri.text?.toString()?.trim() ?: ""
        val ttsResourceId = etTtsResourceId.text?.toString()?.trim() ?: ""

        if (aiBaseUrl.isBlank()) missingFields.add("AI Base URL")
        if (aiApiKey.isBlank()) missingFields.add("AI API Key")
        if (aiModel.isBlank()) missingFields.add("AI Model")

        if (currentAsrEngine() == "online") {
            if (asrAppId.isBlank()) missingFields.add("ASR App ID")
            if (asrToken.isBlank()) missingFields.add("ASR Token")
            if (asrAddress.isBlank()) missingFields.add("ASR Address")
            if (asrUri.isBlank()) missingFields.add("ASR URI")
            if (asrResourceId.isBlank()) missingFields.add("ASR Resource ID")
        }

        if (ttsAppId.isBlank()) missingFields.add("TTS App ID")
        if (ttsToken.isBlank()) missingFields.add("TTS Token")
        if (ttsAddress.isBlank()) missingFields.add("TTS Address")
        if (ttsUri.isBlank()) missingFields.add("TTS URI")
        if (ttsResourceId.isBlank()) missingFields.add("TTS Resource ID")

        if (missingFields.isNotEmpty()) {
            Toast.makeText(
                this,
                "请填写必填项: ${missingFields.joinToString(", ")}",
                Toast.LENGTH_LONG
            ).show()
            return false
        }
        return true
    }

    companion object {
        const val EXTRA_MANDATORY = "extra_mandatory"
    }
}
