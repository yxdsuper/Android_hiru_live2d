package com.zx.hiru.di

import com.zx.hiru.ble.BleManager
import com.zx.hiru.ble.BleRepository
import com.zx.hiru.ble.impl.BleManagerImpl
import com.zx.hiru.ble.impl.BleRepositoryImpl
import com.zx.hiru.config.RuntimeConfigRepository
import com.zx.hiru.data.repository.ConfigRepository
import com.zx.hiru.data.repository.impl.ConfigRepositoryImpl
import com.zx.hiru.domain.usecase.BleInteractionUseCase
import com.zx.hiru.domain.usecase.ConfigUseCase
import com.zx.hiru.domain.usecase.MotionUseCase
import com.zx.hiru.ui.main.MainViewModel
import com.zx.hiru.ui.main.RtcMainViewModel
import com.zx.hiru.ui.settings.SettingsViewModel
import org.koin.android.ext.koin.androidContext
import org.koin.androidx.viewmodel.dsl.viewModel
import org.koin.dsl.module

/**
 * Koin 应用模块
 */
val appModule = module {
    // ViewModel
    viewModel { MainViewModel(get(), get(), get()) }
    viewModel { RtcMainViewModel(androidContext() as android.app.Application, get(), get()) }
    viewModel { SettingsViewModel(get()) }

    // UseCase
    factory { ConfigUseCase(get()) }
    factory { MotionUseCase() }
    factory { BleInteractionUseCase(get()) }

    // Repository
    single<ConfigRepository> { ConfigRepositoryImpl(get()) }
    single<BleRepository> { BleRepositoryImpl(get()) }

    // Service
    single<BleManager> { BleManagerImpl(androidContext()) }

    // Runtime Config Repository
    single { RuntimeConfigRepository() }
}
