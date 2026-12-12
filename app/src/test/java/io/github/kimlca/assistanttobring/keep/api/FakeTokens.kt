package io.github.kimlca.assistanttobring.keep.api

import io.github.kimlca.assistanttobring.core.Secret
import io.github.kimlca.assistanttobring.keep.auth.AccessTokenSource

class FakeTokens(vararg tokens: String) : AccessTokenSource {
    private val queue = ArrayDeque(tokens.toList())
    val invalidated = mutableListOf<String>()
    private var current = queue.removeFirst()

    override fun token() = Secret(current)
    override fun invalidate(token: Secret) {
        invalidated += token.expose()
        current = queue.removeFirstOrNull() ?: current
    }
}
