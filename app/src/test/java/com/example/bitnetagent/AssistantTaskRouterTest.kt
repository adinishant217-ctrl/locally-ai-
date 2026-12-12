package com.example.bitnetagent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantTaskRouterTest {
    @Test
    fun routesObviousPhoneCommandsWithoutLoadingAnLlm() {
        val result = AssistantTaskRouter.classify("Flashlight on kar do")
        assertEquals(AssistantTask.PHONE_CONTROL, result.task)
        assertTrue(result.requiresConfirmation)
    }

    @Test
    fun routesCodeRequestsToCoder() {
        assertEquals(
            AssistantTask.CODING,
            AssistantTaskRouter.classify("Fix this Kotlin exception").task
        )
    }

    @Test
    fun routesWritingRequestsToWriter() {
        assertEquals(
            AssistantTask.WRITING,
            AssistantTaskRouter.classify("Write a polite message to my teacher").task
        )
    }

    @Test
    fun routesExplicitOnlineSearchToSearchHelper() {
        assertEquals(
            AssistantTask.WEB_SEARCH,
            AssistantTaskRouter.classify("Search online for latest Android news").task
        )
    }

    @Test
    fun sendsAmbiguousRequestsToReasoningFallback() {
        assertEquals(
            AssistantTask.GENERAL_REASONING,
            AssistantTaskRouter.classify("What do you think about this?").task
        )
    }
}
