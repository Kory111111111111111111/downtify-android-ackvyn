package com.henriquesebastiao.downtify.feature.connect

import androidx.lifecycle.ViewModelStore
import com.henriquesebastiao.downtify.core.data.session.ServerRepository
import com.henriquesebastiao.downtify.core.model.Capabilities
import com.henriquesebastiao.downtify.core.model.PairingPayload
import com.henriquesebastiao.downtify.core.model.ServerInfo
import com.henriquesebastiao.downtify.core.network.PairingClient
import com.henriquesebastiao.downtify.core.network.ServerProbe
import com.henriquesebastiao.downtify.core.network.discovery.ServerDiscovery
import com.henriquesebastiao.downtify.core.network.session.ClientCertificateManager
import com.henriquesebastiao.downtify.core.network.session.SignOutReason
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ConnectViewModelTest {
    private val server = mockk<ServerRepository>()
    private val store = ViewModelStore()
    private val base = "http://untrusted.example:8000"
    private val info = ServerInfo("server", "NAS", "Downtify", "3.2.0", 1, true, Capabilities())

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
        every { server.signOutReason } returns MutableStateFlow<SignOutReason?>(null)
        every { server.clientCertificate } returns MutableStateFlow<String?>(null)
    }

    @After
    fun tearDown() {
        store.clear()
        Dispatchers.resetMain()
    }

    private fun viewModel() = ConnectViewModel(
        server,
        mockk<ServerDiscovery>(),
        mockk<ClientCertificateManager>(relaxed = true),
    ).also { store.put("connect", it) }

    @Test
    fun linkRequiresExplicitPair() = runTest {
        coEvery { server.check(base) } returns ServerProbe.Result.Found(base, info)
        coEvery { server.pair(base, info, "abcdefgh") } returns PairingClient.Result.WrongCode
        val viewModel = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
        viewModel.onPairingPayload(PairingPayload(base, "server", "abcdefgh"))
        runCurrent()

        assertEquals(ConnectStep.Pair(base, info), viewModel.uiState.value.step)
        assertTrue(viewModel.uiState.value.cleartextWarning)
        assertEquals("abcdefgh", viewModel.code)
        coVerify(exactly = 0) { server.pair(any(), any(), any()) }

        viewModel.pair()
        runCurrent()
        coVerify(exactly = 1) { server.pair(base, info, "abcdefgh") }
    }

    @Test
    fun mismatchedServerNeverPairs() = runTest {
        coEvery { server.check(base) } returns ServerProbe.Result.Found(base, info.copy(serverId = "other"))
        val viewModel = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
        viewModel.onPairingPayload(PairingPayload(base, "server", "abcdefgh"))
        runCurrent()
        viewModel.pair()
        runCurrent()

        assertEquals(ConnectError.OtherServer, viewModel.uiState.value.error)
        assertEquals(ConnectStep.Address, viewModel.uiState.value.step)
        coVerify(exactly = 0) { server.pair(any(), any(), any()) }
    }
}
