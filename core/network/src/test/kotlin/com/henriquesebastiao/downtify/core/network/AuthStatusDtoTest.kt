package com.henriquesebastiao.downtify.core.network

import com.henriquesebastiao.downtify.core.network.dto.AuthStatusDto
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthStatusDtoTest {
    @Test
    fun `parses oidc_enabled and local_login_enabled from auth status`() {
        val status = NetworkJson.decodeFromString<AuthStatusDto>(
            """{"require_sign_in":true,"local_login_enabled":false,"oidc_enabled":true,"signed_in":false}""",
        )
        assertTrue(status.requireSignIn)
        assertFalse(status.localLoginEnabled)
        assertTrue(status.oidcEnabled)
        assertFalse(status.signedIn)
    }

    @Test
    fun `defaults safely when older server omits oidc fields`() {
        val status = NetworkJson.decodeFromString<AuthStatusDto>(
            """{"require_sign_in":true,"signed_in":false}""",
        )
        assertTrue(status.localLoginEnabled)
        assertFalse(status.oidcEnabled)
    }
}
