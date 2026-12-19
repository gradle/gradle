import gradlebuild.nullaway.NullawayAttributes
import gradlebuild.nullaway.NullawayCompatibilityRule
import gradlebuild.nullaway.NullawayState
import gradlebuild.nullaway.NullawayStatusDataTask
import gradlebuild.nullaway.collectNullawayAwareProjects
import gradlebuild.nullaway.nullawayStatusDataVariant
import net.ltgt.gradle.errorprone.CheckSeverity
import net.ltgt.gradle.errorprone.errorprone
import net.ltgt.gradle.nullaway.nullaway

/*
 * Copyright 2022 the original author or authors.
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

plugins {
    id("base")
    id("checkstyle")
    id("codenarc")
    id("net.ltgt.errorprone")
    id("net.ltgt.nullaway")
}

open class ErrorProneProjectExtension(
    val disabledChecks: ListProperty<String>,
    val extraChecks: ListProperty<String>,
    val nullawayEnabled: Property<Boolean>
)

open class ErrorProneSourceSetExtension(
    val enabled: Property<Boolean>
)

val errorproneExtension = project.extensions.create<ErrorProneProjectExtension>(
    "errorprone",
    objects.listProperty<String>(),
    objects.listProperty<String>(),
    objects.property<Boolean>()
).apply {
    disabledChecks.addAll(
        // ENABLE
        "PatternMatchingInstanceof", // We should enable this.
        "StatementSwitchToExpressionSwitch", // We should enable this.
        "StringConcatToTextBlock", // We should enable this.
        "ClassCanBeStatic", // We should enable this.

        // DISCUSS
        "EnumOrdinal", // This violation is ubiquitous, though most are benign.
        "EqualsGetClass", // Let's agree if we want to adopt Error Prone's idea of valid equals()
        "JdkObsolete", // Most of the checks are good, but we do not want to replace all LinkedLists without a good reason
        "ReferenceEquality", // evaluate again in future EP versions https://github.com/gradle/gradle/pull/38269#pullrequestreview-4568989259

        // NEVER
        "AssignmentExpression", // Not using it is more a matter of taste.
        "EffectivelyPrivate", // It is still useful to distinguish between public interface and implementation details of inner classes even though it isn't enforced.
        "InjectOnConstructorOfAbstractClass", // We use abstract injection as a pattern
        "InlineMeSuggester", // Only suppression seems to actually "fix" this, so make it global
        "JavaUtilDate", // We are fine with using Date
        "JavaxInjectOnAbstractMethod", // We use abstract injection as a pattern
        "MissingSummary", // We have another mechanism to check Javadocs on public API
        "NullArgumentForNonNullParameter", // NullAway covers this where enabled, and nullness annotations elsewhere are not reliable enough
        "StringSplitter", // We are fine with using String.split() as is
    )

    // These checks are disabled by default, but we find them useful.
    extraChecks.addAll(
        "EqualsBrokenForNull",
        "EqualsMissingNullable",
    )

    nullawayEnabled.convention(false)
}

nullaway {
    // NullAway can use NullMarked instead, but for the adoption process it is more effective to assume that all gradle code is already annotated.
    // This way we can catch discrepancies in modules easier. We should make all packages NullMarked eventually too, but this is a separate task.
    annotatedPackages.add("org.gradle")
}

dependencies {
    attributesSchema {
        attribute(NullawayAttributes.nullawayAttribute) {
            compatibilityRules.add(NullawayCompatibilityRule::class.java)
        }
    }
}

project.plugins.withType<JavaBasePlugin> {
    project.extensions.getByName<SourceSetContainer>("sourceSets").configureEach {
        val isMainSourceSet = (name == "main")

        val extension = this.extensions.create<ErrorProneSourceSetExtension>(
            "errorprone",
            project.objects.property<Boolean>()
        ).apply {
            // Enable it only for the main source set by default, as incremental Groovy
            // joint-compilation doesn't work with the Error Prone annotation processor
            enabled.convention(isMainSourceSet)
        }

        if (isMainSourceSet) {
            val nullawayAttributeValue = errorproneExtension.nullawayEnabled.map { if (it) NullawayState.ENABLED else NullawayState.DISABLED }

            // We don't care about nullaway in test fixtures or tests, they're written in Groovy anyway.
            NullawayAttributes.addToConfiguration(configurations.named(compileClasspathConfigurationName), nullawayAttributeValue)

            project.plugins.withType<JavaLibraryPlugin> {
                // Only java-library projects get NullAway attributes on their outgoing variants. In this build this includes
                // Kotlin-only projects, which apply java-library through convention plugins, so they block their Java dependents
                // until they set nullawayEnabled too. Projects without the attribute (e.g. external modules) never block.
                NullawayAttributes.addToConfiguration(configurations.named(apiElementsConfigurationName), nullawayAttributeValue)
                NullawayAttributes.addToConfiguration(configurations.named(runtimeElementsConfigurationName), nullawayAttributeValue)

                val collectNullawayStatus = tasks.register<NullawayStatusDataTask>("collectNullawayStatus") {
                    projectPath = project.buildTreePath
                    projectDir = layout.projectDirectory.asFile.relativeTo(layout.settingsDirectory.asFile).invariantSeparatorsPath
                    nullawayEnabled = errorproneExtension.nullawayEnabled
                    compileDependencies = configurations.named(compileClasspathConfigurationName).flatMap {
                        it.incoming.resolutionResult.run {
                            rootComponent.zip(rootVariant, ::collectNullawayAwareProjects)
                        }
                    }
                    outputFile = layout.buildDirectory.file("nullaway/nullaway-status.json")
                }

                // Aggregated by gradlebuild.nullaway-status-report in the root project.
                configurations.consumable("nullawayStatusData") {
                    attributes { nullawayStatusDataVariant(objects) }
                    outgoing.artifact(collectNullawayStatus.flatMap { it.outputFile })
                }
            }
        }

        @Suppress("UnstableApiUsage")
        fun addErrorProneDependency(dep: Provider<out ExternalModuleDependency>) {
            project.dependencies.addProvider(
                annotationProcessorConfigurationName,
                extension.enabled.filter { it }.flatMap { dep }
            )
        }

        if (project.name != "gradle-kotlin-dsl-accessors") {
            val buildDeps = project.versionCatalogs.named("buildLibs")
            addErrorProneDependency(buildDeps.findLibrary("errorProne").get())
            addErrorProneDependency(buildDeps.findLibrary("nullaway").get())
        }

        project.tasks.named<JavaCompile>(this.compileJavaTaskName) {
            options.errorprone {
                enabled = extension.enabled
                checks = errorproneExtension.disabledChecks.map {
                    it.associateWith { CheckSeverity.OFF }
                }
                checks.putAll(errorproneExtension.extraChecks.map {
                    it.associateWith { CheckSeverity.WARN }
                })

                // Suggested fixes of nullness checks should use JSpecify annotations
                option("Nullness:DefaultNullnessAnnotation", "org.jspecify.annotations.Nullable")
                // Apply nullness checks like EqualsMissingNullable outside @NullMarked packages too
                option("Nullness:Conservative", "false")

                nullaway {
                    checkContracts = true
                    jspecifyMode = true
                    severity = errorproneExtension.nullawayEnabled.map { if (it) CheckSeverity.ERROR else CheckSeverity.OFF }
                }
            }
        }
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.errorprone {
        disableWarningsInGeneratedCode = true
        allErrorsAsWarnings = true
    }
}

val codeQuality = tasks.register("codeQuality") {
    dependsOn(tasks.withType<CodeNarc>())
    dependsOn(tasks.withType<Checkstyle>())
    dependsOn(tasks.withType<ValidatePlugins>())
}

tasks.withType<Test>().configureEach {
    shouldRunAfter(codeQuality)
}
tasks.check {
    dependsOn(codeQuality)
}

val rules = configurations.create("rules") {
    isCanBeConsumed = false

    attributes {
        attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.RESOURCES))
    }
}

val buildLibs = if (project.name != "gradle-kotlin-dsl-accessors") {
    project.versionCatalogs.named("buildLibs")
} else {
    null
}

dependencies {
    rules("gradlebuild:code-quality-rules") {
        because("Provides rules defined in XML files")
    }
    codenarc("gradlebuild:code-quality-rules") {
        because("Provides the IntegrationTestFixturesRule implementation")
    }
    buildLibs?.let {
        codenarc(buildLibs.findLibrary("codenarc").get())
        codenarc(buildLibs.findLibrary("kotlinCompilerEmbeddable").get())
        constraints {
            checkstyle(buildLibs.findLibrary("commonsLang3").get()) {
                because("Bump version brought in transitively by Checkstyle, to resolve CVE-2025-48924")
            }
            checkstyle(buildLibs.findLibrary("plexusUtils").get()) {
                because("Checkstyle transitively pulls plexus-utils 3.3.0 which is vulnerable to CVE-2025-67030")
            }
        }
    }
}

fun configFile(fileName: String) = resources.text.fromFile(rules.asFileTree.filter { it.name == fileName })

checkstyle {
    buildLibs?.let {
        toolVersion = buildLibs.findVersion("checkstyle").get().requiredVersion
    }
    config = configFile("checkstyle.xml")
    val projectDirectory = layout.projectDirectory
    configDirectory = rules.elements.map {
        projectDirectory.dir(it.single().asFile.absolutePath).dir("checkstyle")
    }
}

plugins.withType<GroovyBasePlugin> {
    the<SourceSetContainer>().all {
        tasks.register<Checkstyle>(getTaskName("checkstyle", "groovy")) {
            config = configFile("checkstyle-groovy.xml")
            source(allGroovy)
            classpath = compileClasspath
            reports.xml.outputLocation = checkstyle.reportsDir.resolve("${this@all.name}-groovy.xml")
        }
    }
}

codenarc {
    config = configFile("codenarc.xml")
    reportFormat = "console"
}

tasks.withType<CodeNarc>().configureEach {
    if (name.contains("IntegTest")) {
        config = configFile("codenarc-integtests.xml")
    }
    logging.captureStandardOutput(LogLevel.INFO)
}

val SourceSet.allGroovy: SourceDirectorySet
    get() = the<GroovySourceDirectorySet>()
