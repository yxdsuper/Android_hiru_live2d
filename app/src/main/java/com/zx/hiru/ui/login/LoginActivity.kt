package com.zx.hiru.ui.login

import android.content.Intent
import android.os.Bundle
import android.os.CountDownTimer
import android.widget.Button
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.zx.hiru.MainActivity
import com.zx.hiru.R
import com.zx.hiru.data.api.BackendApi
import com.zx.hiru.data.local.JwtManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 登录页面
 *
 * 提供邮箱+验证码登录流程：
 * 1. 用户输入邮箱，点击"发送验证码"获取验证码（60秒倒计时防重复）
 * 2. 用户输入验证码，点击"登录"完成认证
 * 3. 登录成功后保存 JWT Token 并跳转到 MainActivity
 */
class LoginActivity : AppCompatActivity() {

    private lateinit var etEmail: EditText
    private lateinit var etCode: EditText
    private lateinit var btnSendCode: Button
    private lateinit var btnLogin: Button
    private lateinit var progress: ProgressBar

    private var countdownTimer: CountDownTimer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 已登录则直接跳转主页
        JwtManager.init(applicationContext)
        if (JwtManager.isTokenValid()) {
            startActivity(Intent(this, MainActivity::class.java))
            finish()
            return
        }

        setContentView(R.layout.activity_login)

        initViews()
        setupListeners()
    }

    private fun initViews() {
        etEmail = findViewById(R.id.et_email)
        etCode = findViewById(R.id.et_code)
        btnSendCode = findViewById(R.id.btn_send_code)
        btnLogin = findViewById(R.id.btn_login)
        progress = findViewById(R.id.progress)
    }

    private fun setupListeners() {
        // 发送验证码
        btnSendCode.setOnClickListener {
            val email = etEmail.text.toString().trim()
            if (email.isBlank()) {
                Toast.makeText(this, "请输入邮箱", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            sendCode(email)
        }

        // 登录
        btnLogin.setOnClickListener {
            val email = etEmail.text.toString().trim()
            val code = etCode.text.toString().trim()
            if (email.isBlank()) {
                Toast.makeText(this, "请输入邮箱", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (code.isBlank()) {
                Toast.makeText(this, "请输入验证码", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            login(email, code)
        }
    }

    /**
     * 发送验证码
     */
    private fun sendCode(email: String) {
        btnSendCode.isEnabled = false
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    BackendApi.sendCode(email)
                }
                Toast.makeText(this@LoginActivity, "验证码已发送", Toast.LENGTH_SHORT).show()
                startCountdown()
            } catch (e: Exception) {
                btnSendCode.isEnabled = true
                Toast.makeText(
                    this@LoginActivity,
                    e.message ?: "发送验证码失败",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    /**
     * 登录
     */
    private fun login(email: String, code: String) {
        showLoading(true)
        lifecycleScope.launch {
            try {
                val token = withContext(Dispatchers.IO) {
                    BackendApi.login(email, code)
                }
                // 保存 JWT Token
                JwtManager.saveToken(token)
                Toast.makeText(this@LoginActivity, "登录成功", Toast.LENGTH_SHORT).show()
                // 跳转到 MainActivity
                val intent = Intent(this@LoginActivity, MainActivity::class.java)
                startActivity(intent)
                finish()
            } catch (e: Exception) {
                showLoading(false)
                Toast.makeText(
                    this@LoginActivity,
                    e.message ?: "登录失败",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    /**
     * 启动 60 秒倒计时
     */
    private fun startCountdown() {
        countdownTimer = object : CountDownTimer(COUNTDOWN_DURATION, COUNTDOWN_INTERVAL) {
            override fun onTick(millisUntilFinished: Long) {
                btnSendCode.text = "${millisUntilFinished / 1000}s 后重发"
            }

            override fun onFinish() {
                countdownTimer = null
                btnSendCode.isEnabled = true
                btnSendCode.text = "发送验证码"
            }
        }.start()
    }

    /**
     * 显示/隐藏加载状态
     */
    private fun showLoading(loading: Boolean) {
        progress.visibility = if (loading) android.view.View.VISIBLE else android.view.View.GONE
        btnLogin.isEnabled = !loading
        btnSendCode.isEnabled = !loading && countdownTimer == null
    }

    override fun onDestroy() {
        super.onDestroy()
        countdownTimer?.cancel()
        countdownTimer = null
    }

    companion object {
        private const val COUNTDOWN_DURATION = 60_000L
        private const val COUNTDOWN_INTERVAL = 1_000L
    }
}
