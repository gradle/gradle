/*
 * Copyright 2026 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package xdl.gradle.reaction

import com.example.s3test.Checkstyle
import com.example.s3test.Library
import com.example.s3test.record_
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.gradle.api.xdl.BindReaction
import org.gradle.api.xdl.Reaction
import org.gradle.api.xdl.ReactionScope
import org.gradle.testfixtures.ProjectBuilder
import xdl.data.ParseResult as DataParseResult
import xdl.data.Parser as DataParser
import xdl.eval.Evaluator
import xdl.eval.NamedSchema
import xdl.eval.QName
import xdl.eval.RegistryBuildResult
import xdl.eval.SchemaRegistry

/**
 * The facades that [ReflectiveFacadeBinder] gives in a dispatch, the class of an escaped name included, and the
 * `Provider` values that the reactions read through them. The facades are the Java classes of `com.example.s3test`,
 * written by hand in the shape of generated ones.
 */
class ReflectiveFacadeBinderSpec : FunSpec({

    beforeTest { S3Log.reset() }

    val schema = """
        package com.example.s3test

        trait HasName { name: String }

        record record {
          for: String
        }

        root Library with HasName {
          library {
            javaVersion: Int
            nested: record
          }
        }

        extension Checkstyle for HasName {
          checkstyle {
            configFile: String
          }
        }
    """.trimIndent()

    val config = """
        library {
          name "mylib"
          javaVersion 17
          nested {
            for "keyword"
          }
          checkstyle {
            configFile "cs.xml"
          }
        }
    """.trimIndent()

    test("dispatch resolves facades by QName, projects via from(), and reactions read Provider values") {
        val build = SchemaRegistry.build(listOf(NamedSchema("s.xdls", schema)))
        check(build is RegistryBuildResult.Built) { "schema build failed: $build" }
        val parsed = DataParser.parse("c.xdl", config) as DataParseResult.Valid
        val result = Evaluator.evaluate(build.registry, parsed.file, parsed.sourceMap)
        check(result.errors.isEmpty()) { "eval errors: ${result.errors.map { it.message }}" }

        val providers = ProjectBuilder.builder().build().providers
        val binder = ReflectiveFacadeBinder(providers)
        val registry = ReactionRegistry.scan(S3Reactions::class.java)
        val unhandled = mutableListOf<String>()

        ReactionDispatcher(registry, binder) { qname, _ -> unhandled += qname.last }
            .dispatch(StubS3Context(), result.definition!!)

        S3Log.invocations shouldContainExactlyInAnyOrder
            listOf("Library:mylib:17", "Checkstyle:cs.xml", "record:keyword")
        unhandled shouldBe emptyList()
    }

    test("facadeClassFor resolves a decl name Java cannot spell through the `_`-escape") {
        val binder = ReflectiveFacadeBinder(ProjectBuilder.builder().build().providers)
        val cls = binder.facadeClassFor(QName(listOf("com", "example", "s3test", "record")))
        cls?.name shouldBe "com.example.s3test.record_"
        // A declaration whose name is the escaped name of `record` (see `JavaNames.javaName`).
        binder.facadeClassFor(QName(listOf("com", "example", "s3test", "record_"))) shouldBe null
    }

    test("facadeClassFor returns null for a qname with no facade on the classpath") {
        val binder = ReflectiveFacadeBinder(ProjectBuilder.builder().build().providers)
        binder.facadeClassFor(QName(listOf("com", "example", "s3test", "NoSuchFacade"))) shouldBe null
    }

    test("facadeClassFor consults the classloader once per distinct qname, keyed by value") {
        var lookups = 0
        val countingLoader = object : ClassLoader(null) {
            override fun findClass(name: String): Class<*> {
                lookups++
                throw ClassNotFoundException(name)
            }
        }
        val binder = ReflectiveFacadeBinder(ProjectBuilder.builder().build().providers, countingLoader)

        binder.facadeClassFor(QName(listOf("no", "such", "Facade"))) shouldBe null
        binder.facadeClassFor(QName(listOf("no", "such", "Facade"))) shouldBe null
        lookups shouldBe 1
    }
})

class StubS3Context

object S3Log {
    val invocations = mutableListOf<String>()
    fun reset() = invocations.clear()
}

class S3LibraryReaction : Reaction<Library, StubS3Context> {
    override fun on(data: Library, context: StubS3Context, scope: ReactionScope) {
        S3Log.invocations += "Library:${data.name().get()}:${data.javaVersion().get()}"
    }
}

class S3CheckstyleReaction : Reaction<Checkstyle, StubS3Context> {
    override fun on(data: Checkstyle, context: StubS3Context, scope: ReactionScope) {
        S3Log.invocations += "Checkstyle:${data.configFile().get()}"
    }
}

/** The reaction to the facade of the record named `record`, whose property `for` it reads as `for_()`. */
class S3RecordReaction : Reaction<record_, StubS3Context> {
    override fun on(data: record_, context: StubS3Context, scope: ReactionScope) {
        S3Log.invocations += "record:${data.for_().get()}"
    }
}

@BindReaction(S3LibraryReaction::class)
@BindReaction(S3CheckstyleReaction::class)
@BindReaction(S3RecordReaction::class)
class S3Reactions
