package io.github.kimlca.keeptobring.keep.api

import io.github.kimlca.keeptobring.core.Secret
import io.github.kimlca.keeptobring.keep.auth.AccessTokenSource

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
