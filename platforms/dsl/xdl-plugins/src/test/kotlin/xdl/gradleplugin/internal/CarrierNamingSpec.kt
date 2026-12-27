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

package xdl.gradleplugin.internal

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe

/** The carrier naming of a plugin id: the derived third-party package, the built-in override, and the id grammar. */
class CarrierNamingSpec : FunSpec({

    test("the carrier FQN escapes the id injectively") {
        val cases = mapOf(
            // The simple name is the id's last segment, PascalCased, + `Plugin`.
            "com.example.foo" to "com.example.foo.xdl.FooPlugin",
            "a.b" to "a.b.xdl.BPlugin",
            // A hyphen becomes `$h$` in the package, so `a-b` and `a_b` no longer collide even though both name `AB`.
            "a-b" to "a\$h\$b.xdl.ABPlugin",
            "a_b" to "a_b.xdl.ABPlugin",
            // A hyphen in a realistic namespaced id: `$h$` in the package, and the last segment splits into `FooBar`.
            "com.foo-bar" to "com.foo\$h\$bar.xdl.FooBarPlugin",
            // An interior keyword is prefixed `$k$`; a leading-digit segment `$n$`. The last segment `9to5` would
            // start the class name with a digit, so it is prefixed with `_`.
            "com.int.9to5" to "com.\$k\$int.\$n\$9to5.xdl._9to5Plugin",
            // A segment that both starts with a digit and holds a hyphen takes both; the name splits on `-`.
            "9-5" to "\$n\$9\$h\$5.xdl._95Plugin",
            // Case is preserved.
            "com.example.Foo" to "com.example.Foo.xdl.FooPlugin",
            // No namespace: the `xdl` marker still makes a valid two-segment package.
            "greeting" to "greeting.xdl.GreetingPlugin",
            // Gradle's own built-in: the fully-qualified id lands the carrier under `org.gradle`, same rule as any id.
            "org.gradle.declarative-plugins" to "org.gradle.declarative\$h\$plugins.xdl.DeclarativePluginsPlugin",
        )
        for ((pluginId, fqn) in cases) {
            CarrierNaming.carrierFqn(pluginId) shouldBe fqn
        }
    }

    test("the derived naming is injective: distinct ids never map to one carrier FQN") {
        // The historical collision families of the old rule (separators, case, a mix), plus edge cases.
        val ids = listOf(
            "a.b", "a-b", "a_b", "a.B", "aB", "A.B", "AB",
            "com.example.foo", "com.example.Foo", "com-example-foo",
            "int", "int.x", "9to5", "9-5", "class.of", "true.x",
            "foo-bar.com", "foo_bar.com", "foo.bar.com",
        )
        val fqns = ids.map { CarrierNaming.carrierFqn(it) }
        fqns.toSet().size shouldBe ids.size
    }

    test("pluginIdProblem accepts ids in the plugin-id grammar") {
        for (id in listOf("com.example.foo", "a-b", "a_b", "9to5", "int", "greeting")) {
            CarrierNaming.pluginIdProblem(id).shouldBeNull()
        }
    }

    test("pluginIdProblem rejects an id outside the grammar") {
        for (id in listOf("a\$b", "a/b", "a b", "a..b", "")) {
            CarrierNaming.pluginIdProblem(id).shouldNotBeNull()
        }
    }
})
