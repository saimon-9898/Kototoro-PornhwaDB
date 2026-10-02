package org.skepsun.kototoro.pornhwadb

import org.skepsun.kototoro.parsers.model.ContentSource
import org.skepsun.kototoro.parsers.model.ContentType

/**
 * Shared Android-free [ContentSource] for the PornhwaDB tests.
 *
 * The `:app` ContentSource factory pulls in platform classes that a JVM unit test cannot load, and
 * the parser-api interface is trivial to satisfy directly. Declared once here because each test
 * file that declared its own copy produced a redeclaration error.
 */
internal object PornhwaDbTestSource : ContentSource {
    override val name: String = "TEST"
    override val locale: String = "en"
    override val contentType: ContentType = ContentType.MANGA
}