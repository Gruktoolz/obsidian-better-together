package dev.obsidianreborn.android.auth

import java.net.SocketTimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class MicrosoftAccountTest {
  @Test fun launcherProfileTokenUsesXboxFallbackOnlyWhenNecessary() {
    val endpoints=mutableListOf<String>()
    val primary=MicrosoftAccount.minecraftTokens("fixture") {endpoint,body ->
      endpoints+=endpoint
      assertEquals("PC_LAUNCHER",body.getString("platform"))
      JSONObject().put("access_token","launcher-fixture")
    }
    assertEquals("launcher-fixture",primary.getString("access_token"))
    assertEquals(listOf("launcher/login"),endpoints)
    endpoints.clear()
    val fallback=MicrosoftAccount.minecraftTokens("fixture") {endpoint,body ->
      endpoints+=endpoint
      if(endpoint=="launcher/login")throw java.io.IOException("fixture refusal")
      assertEquals("fixture",body.getString("identityToken"))
      JSONObject().put("access_token","fallback-fixture")
    }
    assertEquals("fallback-fixture",fallback.getString("access_token"))
    assertEquals(listOf("launcher/login","authentication/login_with_xbox"),endpoints)
  }
  private val endpoint = "https://login.microsoftonline.com/consumers/oauth2/v2.0/token"
  @Test fun pendingAndSlowDownHttp400EventuallySucceed() = runBlocking {
    val replies = ArrayDeque(listOf(
      MicrosoftAccount.decodeResponse(endpoint,400,"""{"error":"authorization_pending"}""",allowOAuthErrors=true),
      MicrosoftAccount.decodeResponse(endpoint,400,"""{"error":"slow_down"}""",allowOAuthErrors=true),
      MicrosoftAccount.decodeResponse(endpoint,200,"""{"access_token":"fixture"}""",allowOAuthErrors=true),
    ))
    val waits = mutableListOf<Long>()
    val result = MicrosoftAccount.pollForMicrosoftTokens("fixture","fixture",5,Long.MAX_VALUE,
      wait={ waits.add(it) },requestTokens={ replies.removeFirst() })
    assertEquals("fixture",result.getString("access_token"))
    assertEquals(listOf(5000L,5000L,10000L),waits)
  }
  @Test fun timeoutBacksOffAndCancellationStopsPolling() = runBlocking {
    var attempts=0
    val waits=mutableListOf<Long>()
    MicrosoftAccount.pollForMicrosoftTokens("fixture","fixture",5,Long.MAX_VALUE,
      wait={ waits.add(it) },requestTokens={
        if(attempts++ == 0) throw SocketTimeoutException()
        JSONObject().put("access_token","fixture")
      })
    assertEquals(listOf(5000L,10000L),waits)
    attempts=0
    try {
      MicrosoftAccount.pollForMicrosoftTokens("fixture","fixture",5,Long.MAX_VALUE,
        wait={ throw CancellationException() },requestTokens={ attempts++;JSONObject() })
      fail("Cancellation must propagate")
    } catch(expected: CancellationException) { assertEquals(0,attempts) }
  }
  @Test fun expiredCodeNeverSendsAnotherRequest() = runBlocking {
    val error=runCatching { MicrosoftAccount.pollForMicrosoftTokens("fixture","fixture",5,System.nanoTime()-1,
      wait={ fail("Must not wait") },requestTokens={ fail("Must not poll");JSONObject() }) }.exceptionOrNull()
    assertTrue(error?.message.orEmpty().contains("expiró"))
  }
  @Test fun xstsErrorsSurviveHttpFailure() {
    val error=runCatching { MicrosoftAccount.decodeResponse("https://xsts.auth.xboxlive.com/xsts/authorize",401,"""{"XErr":2148916233}""") }.exceptionOrNull()
    assertTrue(error?.message.orEmpty().contains("perfil de Xbox"))
  }
  @Test fun rawErrorsNeverLeakIntoMessagesAndNonPollingRequestsReject400() {
    for(polling in listOf(false,true)) {
      val result=runCatching { MicrosoftAccount.decodeResponse(endpoint,500,"""{"error_description":"private-fixture-token"}""",allowOAuthErrors=polling) }
      assertTrue(result.isFailure)
      assertFalse(result.exceptionOrNull()?.message.orEmpty().contains("private-fixture-token"))
    }
    assertTrue(runCatching { MicrosoftAccount.decodeResponse(endpoint,400,"""{"error":"authorization_pending"}""") }.isFailure)
  }

  @Test fun minecraftForbiddenReportsKnownRegistrationReasonWithoutLeakingBody() {
    val known = runCatching {
      MicrosoftAccount.decodeResponse(
        "https://api.minecraftservices.com/authentication/login_with_xbox",
        403,
        """{"error":"Forbidden","errorMessage":"Invalid app registration","debug":"private-token-fixture"}""",
        isMinecraft = true,
      )
    }.exceptionOrNull()?.message.orEmpty()
    assertTrue(known.contains("Invalid app registration"))
    assertFalse(known.contains("private-token-fixture"))

    val unknown = runCatching {
      MicrosoftAccount.decodeResponse(
        "https://api.minecraftservices.com/authentication/login_with_xbox",
        403,
        """{"errorMessage":"arbitrary-private-service-detail"}""",
        isMinecraft = true,
      )
    }.exceptionOrNull()?.message.orEmpty()
    assertTrue(unknown.contains("HTTP 403"))
    assertFalse(unknown.contains("arbitrary-private-service-detail"))
  }
}
