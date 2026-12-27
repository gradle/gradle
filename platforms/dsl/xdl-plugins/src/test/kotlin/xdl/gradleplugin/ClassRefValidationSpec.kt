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

package xdl.gradleplugin

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.string.shouldContain
import xdl.eval.NamedSchema
import xdl.gradle.BootstrapSchemas

/**
 * The refusal of a class reference that Java cannot spell, in the `implementationClass` or the `reactions` of a plugin
 * descriptor (`classRefErrors` in `Codegen.kt`).
 */
class ClassRefValidationSpec : FunSpec({

    val pluginSchema = NamedSchema(
        "plugin.xdls",
        """
        package com.example.plugin

        root App {
          app {
            name: String
          }
        }
        """.trimIndent(),
    )

    fun validate(config: String) =
        Codegen.generate(listOf(pluginSchema), BootstrapSchemas.all(), mapOf("com.example.foo.xdl" to config))

    fun failure(config: String): CodegenException = shouldThrow<CodegenException> { validate(config) }

    test("legal class references pass — nested source spellings included") {
        // `Outer.Inner` is a nested class by its canonical name; see `JavaNames.classRefProblem`. Its binary name,
        // `Outer$Inner`, does not parse as a symbol (`README.md`, "Symbol").
        validate(
            "plugin {\n" +
                "  implementationClass :com.example.FooPlugin\n" +
                "  reactions [:com.example.FooReaction, :com.example.Outer.Inner]\n" +
                "}\n"
        )
    }

    test("a hyphenated reactions entry fails codegen, located at the symbol") {
        val ex = failure("plugin {\n  reactions [:my-plugin.Foo]\n}\n")

        ex.message!! shouldContain "com.example.foo.xdl:2:14:"
        ex.message!! shouldContain
            "class reference ':my-plugin.Foo' is not a valid Java class name: " +
            "segment 'my-plugin' is not a Java identifier; a ClassRef is a class's " +
            "fully-qualified name as written in Java source"
    }

    test("a keyword-segmented implementationClass fails codegen, located at the symbol") {
        val ex = failure("plugin {\n  implementationClass :for.Foo\n}\n")

        ex.message!! shouldContain "com.example.foo.xdl:2:23:"
        ex.message!! shouldContain
            "class reference ':for.Foo' is not a valid Java class name: " +
            "segment 'for' is a reserved Java name; a ClassRef is a class's " +
            "fully-qualified name as written in Java source"
    }

    test("reactions under a qualified head are pasted into the carrier") {
        // Deliberate: this test is not a golden scenario, since `GoldenCompileSpec` compiles the carrier of every
        // scenario, and these reaction classes do not exist.
        val output = validate(
            "xdl.gradle.bootstrap.plugin {\n" +
                "  reactions [:com.example.FooReaction, :com.example.Outer.Inner]\n" +
                "}\n"
        )
        val carrier = output.javaFiles.values.single { "@org.gradle.api.xdl.PluginDefaults" in it }
        carrier shouldContain "@org.gradle.api.xdl.BindReaction(com.example.FooReaction.class)"
        carrier shouldContain "@org.gradle.api.xdl.BindReaction(com.example.Outer.Inner.class)"
    }

    test("a hyphenated reactions entry under a qualified head fails codegen, located at the symbol") {
        val ex = failure("xdl.gradle.bootstrap.plugin {\n  reactions [:my-plugin.Foo]\n}\n")

        ex.message!! shouldContain "com.example.foo.xdl:2:14:"
        ex.message!! shouldContain "class reference ':my-plugin.Foo' is not a valid Java class name"
    }

    test("an earlier structural error still wins the positional pool") {
        // The unknown host root is at 1:1, and the class reference at 2:14.
        val ex = failure("pluginX {\n  reactions [:my-plugin.Foo]\n}\n")

        ex.message!! shouldContain "pluginX"
    }
})
