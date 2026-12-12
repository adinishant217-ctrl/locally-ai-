package com.example.bitnetagent

import java.util.Locale

enum class AssistantTask {
    PHONE_CONTROL,
    CODING,
    WRITING,
    WEB_SEARCH,
    GENERAL_REASONING,
}

data class RoutedTask(
    val task: AssistantTask,
    val confidence: Float,
    val requiresConfirmation: Boolean = false,
)

/**
 * Zero-inference fast path for obvious commands.
 *
 * This is deliberately conservative: uncertain or unsupported requests go to the main
 * reasoning model. The InDIM classifier will be added as a learned fallback, not used as
 * an unrestricted planner or as authorization to execute a phone action.
 */
object AssistantTaskRouter {
    fun classify(text: String): RoutedTask {
        val value = normalize(text)
        if (value.isBlank()) return RoutedTask(AssistantTask.GENERAL_REASONING, 0f)

        if (containsAny(
                value,
                "open app", "launch app", "turn on", "turn off", "enable ", "disable ",
                "set brightness", "set volume", "phone setting", "wifi", "bluetooth",
                "flashlight", "torch", "airplane mode", "battery saver",
                "kholo", "chalu karo", "band karo", "on kar", "off kar",
                "brightness badha", "volume badha", "setting change"
            )
        ) {
            return RoutedTask(AssistantTask.PHONE_CONTROL, 0.92f, requiresConfirmation = true)
        }

        if (containsAny(
                value,
                "code", "kotlin", "java", "python", "javascript", "typescript", "gradle",
                "debug", "compiler", "function", "class ", "stack trace", "exception",
                "fix this bug", "review this code", "write a program", "sql query"
            )
        ) {
            return RoutedTask(AssistantTask.CODING, 0.90f)
        }

        if (containsAny(
                value,
                "write ", "rewrite", "rephrase", "correct grammar", "make this polite",
                "draft ", "email", "message to", "caption", "translate", "summarize this",
                "likh do", "message likho", "translate karo", "short kar do"
            )
        ) {
            return RoutedTask(AssistantTask.WRITING, 0.88f)
        }

        if (containsAny(
                value,
                "search", "search for", "search web", "search online", "latest", "latest news", "current", "current price",
                "look up", "look up online", "find out", "find on internet", "news about", "weather", "price of",
                "google this", "internet par search", "online dhundo", "aaj ki khabar", "taaza khabar", "abhi ka update"
            )
        ) {
            return RoutedTask(AssistantTask.WEB_SEARCH, 0.94f)
        }

        return RoutedTask(AssistantTask.GENERAL_REASONING, 0.55f)
    }

    private fun normalize(text: String): String =
        text.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")

    private fun containsAny(value: String, vararg phrases: String): Boolean =
        phrases.any(value::contains)
}
