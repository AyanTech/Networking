package ir.ayantech.ayannetworking.v2.api

import com.sun.net.httpserver.HttpServer
import ir.ayantech.networking.ayanModel.Language
import ir.ayantech.networking.ayanModel.LogLevel
import ir.ayantech.networking.v2.AyanApi
import ir.ayantech.networking.v2.api.AyanApiRequirements
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AcceptLanguageTest {
    private lateinit var server: HttpServer
    private val clients = mutableListOf<AyanApi>()
    private val receivedLanguages = ConcurrentLinkedQueue<List<String>>()
    private val requestArrived = CountDownLatch(1)
    private val releaseResponse = CountDownLatch(1)
    private val serverExecutor = Executors.newCachedThreadPool()

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = serverExecutor
        server.createContext("/") { exchange ->
            exchange.use {
                receivedLanguages.add(exchange.requestHeaders["Accept-Language"].orEmpty())
                exchange.requestBody.use { it.readBytes() }
                if (exchange.requestURI.path == "/held") {
                    requestArrived.countDown()
                    check(releaseResponse.await(10, TimeUnit.SECONDS))
                }
                val response = """{"Parameters":{"value":"ready"},"Status":{"Code":"G00000"}}"""
                    .toByteArray()
                exchange.responseHeaders.set("Content-Type", "application/json")
                exchange.sendResponseHeaders(200, response.size.toLong())
                exchange.responseBody.use { it.write(response) }
            }
        }
        server.start()
    }

    @After
    fun tearDown() {
        releaseResponse.countDown()
        clients.forEach { it.apiCall.httpClient.close() }
        server.stop(0)
        serverExecutor.shutdownNow()
    }

    @Test
    fun switchesBothDirectionsOnTheSameHttpClient() = runBlocking {
        // Arrange
        val api = createApi(Language.PERSIAN)
        val httpClient = api.apiCall.httpClient

        // Act
        request(api)
        api.updateAcceptLanguage(Language.ENGLISH)
        request(api)
        api.updateAcceptLanguage(Language.PERSIAN)
        request(api)

        // Assert
        assertEquals(listOf(listOf("fa"), listOf("en"), listOf("fa")), receivedLanguages.toList())
        assertSame(httpClient, api.apiCall.httpClient)
    }

    @Test
    fun appliesUpdateBeforeLazyClientCreation() = runBlocking {
        // Arrange
        val api = createApi(Language.PERSIAN)

        // Act
        api.updateAcceptLanguage(Language.ENGLISH)
        request(api)

        // Assert
        assertEquals(listOf(listOf("en")), receivedLanguages.toList())
    }

    @Test
    fun keepsLanguageIndependentBetweenApiInstances() = runBlocking {
        // Arrange
        val firstApi = createApi(Language.PERSIAN)
        val secondApi = createApi(Language.PERSIAN)

        // Act
        firstApi.updateAcceptLanguage(Language.ENGLISH)
        request(firstApi)
        request(secondApi)

        // Assert
        assertEquals(listOf(listOf("en"), listOf("fa")), receivedLanguages.toList())
    }

    @Test
    fun preservesInFlightRequestAndUsesUpdatedLanguageForNextRequest() = runBlocking {
        // Arrange
        val api = createApi(Language.PERSIAN)

        // Act
        val inFlight = async(Dispatchers.IO) {
            request(api, "held")
        }
        try {
            val arrived = withContext(Dispatchers.IO) {
                requestArrived.await(10, TimeUnit.SECONDS)
            }
            assertTrue("The first request must reach the server before switching language", arrived)
            api.updateAcceptLanguage(Language.ENGLISH)
            request(api)
        } finally {
            releaseResponse.countDown()
        }
        inFlight.await()

        // Assert
        assertEquals(listOf(listOf("fa"), listOf("en")), receivedLanguages.toList())
    }

    private fun createApi(language: Language): AyanApi {
        val requirements = AyanApiRequirements(
            userAgent = "language-test",
            baseUrl = "http://127.0.0.1:${server.address.port}/",
            getUserToken = { "test-token" },
            pathUrl = null,
            timeout = 15.seconds,
            headers = hashMapOf(),
            stringParameters = false,
            setNoProxy = true,
            logLevel = LogLevel.DO_NOT_LOG,
            language = language,
        )
        // The builder reads Android package metadata, unavailable in local JVM tests.
        val constructor = AyanApi::class.java.getDeclaredConstructor(AyanApiRequirements::class.java)
        constructor.isAccessible = true
        return constructor.newInstance(requirements).also { clients.add(it) }
    }

    private suspend fun request(api: AyanApi, endPoint: String = "") {
        val result = api.post<Payload, Payload>(Payload("request"), endPoint)
        assertEquals(Payload("ready"), result.getOrThrow())
    }

    @Serializable
    private data class Payload(val value: String)
}
