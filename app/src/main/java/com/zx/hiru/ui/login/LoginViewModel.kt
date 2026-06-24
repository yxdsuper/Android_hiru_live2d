package com.zx.hiru.ui.login

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 登录状态
 */
sealed class LoginState {
    /** 空闲状态 */
    object Idle : LoginState()
    /** 加载中 */
    object Loading : LoginState()
    /** 登录成功 */
    object Success : LoginState()
    /** 出错 */
    data class Error(val message: String) : LoginState()
}

/**
 * 登录 ViewModel
 *
 * 管理登录页面状态（loading / error / success）
 */
class LoginViewModel : ViewModel() {

    private val _state = MutableStateFlow<LoginState>(LoginState.Idle)
    val state: StateFlow<LoginState> = _state.asStateFlow()

    /**
     * 设置为加载中
     */
    fun setLoading() {
        _state.value = LoginState.Loading
    }

    /**
     * 设置为成功
     */
    fun setSuccess() {
        _state.value = LoginState.Success
    }

    /**
     * 设置为出错
     */
    fun setError(message: String) {
        _state.value = LoginState.Error(message)
    }

    /**
     * 重置为空闲状态
     */
    fun reset() {
        _state.value = LoginState.Idle
    }
}
