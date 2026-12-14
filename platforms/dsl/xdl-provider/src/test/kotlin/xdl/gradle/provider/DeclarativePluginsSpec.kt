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

package xdl.gradle.provider

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.gradle.api.xdl.BindReaction
import org.gradle.api.xdl.PluginDefaults
import org.gradle.api.xdl.Reaction
import org.gradle.api.xdl.ReactionScope
import org.gradle.xdl.provider.DeclarativePlugins

/**
 * [DeclarativePlugins.isDeclarative] on the classes of the test classloader, which resolves the annotations of the
 * XDL SPI.
 */
class DeclarativePluginsSpec : FunSpec({

    test("a plugin carrying @BindReaction is declarative") {
        DeclarativePlugins.isDeclarative(ReactionCarrier::class.java) shouldBe true
    }

    test("a plugin carrying repeated @BindReaction (a @BindReactions container) is declarative") {
        DeclarativePlugins.isDeclarative(TwoReactionCarrier::class.java) shouldBe true
    }

    test("a plugin carrying @PluginDefaults is declarative") {
        DeclarativePlugins.isDeclarative(DefaultsCarrier::class.java) shouldBe true
    }

    test("a plugin carrying no xdl SPI annotation is not declarative") {
        DeclarativePlugins.isDeclarative(PlainPlugin::class.java) shouldBe false
    }

    test("an unrelated annotation does not make a plugin declarative") {
        DeclarativePlugins.isDeclarative(UnrelatedlyAnnotated::class.java) shouldBe false
    }
})

@Suppress("EmptyFunctionBlock") // The spec reads only the annotations that name the reaction.
private class TestReaction : Reaction<Any, Any> {
    override fun on(data: Any, context: Any, scope: ReactionScope) {}
}

@BindReaction(TestReaction::class)
private class ReactionCarrier

@BindReaction(TestReaction::class)
@BindReaction(TestReaction::class)
private class TwoReactionCarrier

@PluginDefaults(pluginId = "com.example.defaults")
private class DefaultsCarrier

private class PlainPlugin

@Retention(AnnotationRetention.RUNTIME)
private annotation class Unrelated

@Unrelated
private class UnrelatedlyAnnotated
