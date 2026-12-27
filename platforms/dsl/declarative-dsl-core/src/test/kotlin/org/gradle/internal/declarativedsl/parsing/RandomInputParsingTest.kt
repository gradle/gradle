package org.gradle.internal.declarativedsl.parsing

import org.gradle.internal.declarativedsl.language.ParsingError
import org.gradle.internal.declarativedsl.language.SingleFailureResult
import org.gradle.internal.declarativedsl.language.SourceData
import org.gradle.internal.declarativedsl.language.UnsupportedConstruct
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.io.File
import java.util.stream.Collectors

class RandomInputParsingTest {

    companion object {
        @JvmStatic
        fun data(): List<Arguments> {
            val inputDirectory = this::class.java.getResource("random")?.file?.let { File(it) } ?: error("missing input folder")
            return inputDirectory.walk().filter { it.isFile }.map { Arguments.of(it.relativeTo(inputDirectory).toString(), it) }.toList()
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("data")
    fun test(id: String, file: File) {
        val input = file.readText(Charsets.UTF_8).unescapeUnicode()
        val parsingResult = ParseTestUtil.parse(input)
        assertTrue(
            parsingResult.allFailures.isEmpty(),
            "Failures while parsing file $id: ${format(parsingResult.allFailures)}"
        )
    }

    private
    fun String.unescapeUnicode() = replace("\\\\u([0-9A-Fa-f]{4})".toRegex()) {
        String(Character.toChars(it.groupValues[1].toInt(radix = 16)))
    }

    private
    fun format(failures: List<SingleFailureResult>): List<String> =
        failures.stream()
            .map { "\n\t${formatFailure(it)}" }
            .collect(Collectors.toList())

    private
    fun formatFailure(failure: SingleFailureResult) =
        when (failure) {
            is UnsupportedConstruct -> "${location(failure.erroneousSource)}: unsupported language feature: ${failure.languageFeature}"
            is ParsingError -> "${location(failure.erroneousSource)}: parsing error: ${failure.message}"
        }

    private
    fun location(ast: SourceData): String =
        if (ast.lineRange.first != -1) "${ast.lineRange.first}:${ast.startColumn}" else ""

}
