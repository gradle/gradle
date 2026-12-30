/*
 * Copyright 2019 the original author or authors.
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

package org.gradle.kotlin.dsl.provider.plugins.precompiled

import org.gradle.api.internal.initialization.ClassLoaderScope
import org.gradle.api.internal.plugins.ExtensionContainerInternal
import org.gradle.api.plugins.ExtensionAware
import org.gradle.api.plugins.ExtensionsSchema
import org.gradle.api.reflect.TypeOf
import org.gradle.declarative.dsl.evaluation.InterpretationSequence
import org.gradle.internal.extensibility.DefaultExtensionsSchema
import org.gradle.kotlin.dsl.accessors.ContainerElementFactoryEntry
import org.gradle.kotlin.dsl.accessors.ProjectSchemaEntry
import org.gradle.kotlin.dsl.accessors.ProjectFeatureEntry
import org.gradle.kotlin.dsl.provider.plugins.DefaultProjectSchemaProvider
import org.gradle.kotlin.dsl.provider.plugins.KotlinDslDclSchemaCollector
import org.gradle.kotlin.dsl.provider.plugins.NestedModels
import org.gradle.kotlin.dsl.provider.plugins.typeOf
import org.gradle.features.internal.binding.ProjectFeatureDeclarations
import org.hamcrest.CoreMatchers.equalTo
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.Test
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock


class DefaultProjectSchemaProviderTest {

    @Test
    fun `chooses first public interface in type hierarchy`() {

        val androidExtensionsSchema = DefaultExtensionsSchema.create(
            listOf(
                extensionSchema(
                    "kotlinOptions",
                    typeOf<KotlinJvmOptionsImpl>()
                )
            )
        )

        val androidExtensions = mock<ExtensionContainerInternal> {
            on { extensionsSchema } doReturn androidExtensionsSchema
            on { getByName("kotlinOptions") } doReturn KotlinJvmOptionsImpl()
        }

        val androidExtension = mock<AndroidExtension> {
            on { extensions } doReturn androidExtensions
        }

        assertThat(
            DefaultProjectSchemaProvider(object : KotlinDslDclSchemaCollector {
                override fun collectContainerFactories(interpretationSequence: InterpretationSequence, classLoaderScope: ClassLoaderScope): List<ContainerElementFactoryEntry<TypeOf<*>>> = emptyList()
                override fun collectNestedModels(interpretationSequence: InterpretationSequence, classLoaderScope: ClassLoaderScope): NestedModels = emptyList()
                override fun collectProjectTypes(projectFeatureDeclarations: ProjectFeatureDeclarations): List<ProjectFeatureEntry<TypeOf<*>>> = emptyList()
            }).targetSchemaFor(
                androidExtension,
                typeOf<AndroidExtension>(),
                mock<ClassLoaderScope>()
            ).extensions,
            equalTo(
                listOf(
                    ProjectSchemaEntry(
                        typeOf<AndroidExtension>(),
                        "kotlinOptions",
                        typeOf<KotlinJvmOptions>()
                    )
                )
            )
        )
    }

    interface AndroidExtension : ExtensionAware

    internal
    class KotlinJvmOptionsImpl : KotlinJvmOptionsBase()

    internal
    open class KotlinJvmOptionsBase : KotlinJvmOptions

    interface KotlinJvmOptions

    private
    fun <T> extensionSchema(name: String, publicType: TypeOf<T>): ExtensionsSchema.ExtensionSchema = mock {
        on { getName() } doReturn name
        on { getPublicType() } doReturn publicType
    }
}
