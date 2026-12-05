package com.blustroke.app

import kotlin.test.assertEquals

/**
 * Asserts the transducer role wiring both config builders share: the four roles
 * asked for, in order, and the path each resolved to. The streaming and offline
 * transducer configs are different types, so the callers pass the fields.
 */
internal fun assertTransducerWiring(
    asked: List<String>,
    encoder: String,
    decoder: String,
    joiner: String,
    tokens: String,
) {
    assertEquals(listOf("encoder", "decoder", "joiner", "tokens"), asked)
    assertEquals("/models/encoder", encoder)
    assertEquals("/models/decoder", decoder)
    assertEquals("/models/joiner", joiner)
    assertEquals("/models/tokens", tokens)
}
