/*
 * Copyright 2025 the original author or authors.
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

package org.gradle.internal.declarativedsl.agp

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.modes.ToBeFixedForConfigurationCache
import org.gradle.integtests.fixtures.versions.AndroidGradlePluginVersions
import org.gradle.test.fixtures.dsl.GradleDsl
import org.gradle.test.precondition.Requires
import org.gradle.test.preconditions.JdkVersionTestPreconditions
import spock.lang.Ignore

@Ignore("AGP does not yet support the binding API")
class DeclarativeAgpSmokeSpec extends AbstractIntegrationSpec {

    private final AndroidGradlePluginVersions agpVersions = new AndroidGradlePluginVersions()

    @ToBeFixedForConfigurationCache
    @Requires(value = JdkVersionTestPreconditions.Jdk11OrLater, reason = "AGP dependencies require Java 11")
    def 'a declarative project configures successfully with AGP'() {
        executer.usingInitScript(agpVersions.createAgpNightlyRepositoryInitScript())
        // Declarative settings scripts only accept the named repository calls, so the mirrors are applied by init script
        executer.withRepositoryMirrors()
        given:
        file("gradle.properties") << "android.experimental.declarative=true"

        getSettingsFile(GradleDsl.DECLARATIVE) << """
            pluginManagement {
                repositories {
                    google()
                    mavenCentral()
                }
            }

            plugins {
                id("com.android.ecosystem").version("${agpVersions.nightlies.last()}")
            }

            dependencyResolutionManagement {
                repositories {
                    google()
                    mavenCentral()
                }
            }

            include(":lib")

            defaults {
                androidApp {
                    compileSdk = 34
                }

                androidLibrary {
                    compileSdk = 34
                    dependenciesDcl {
                        testImplementation("junit:junit:4.13.2")
                    }
                }
            }
        """

        getBuildFile(GradleDsl.DECLARATIVE, "lib") << """
            androidLibrary {
                namespace = "com.example.lib"
                compileOptions {
                    sourceCompatibility = VERSION_17
                    targetCompatibility = VERSION_17
                }
                defaultConfig {
                    minSdk = 24
                    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
                }
                buildTypes {
                    buildType("debug") {
                        isMinifyEnabled = false
                    }
                    buildType("release") {
                        isMinifyEnabled = true
                    }
                    buildType("staging"){
                        isMinifyEnabled = false
                    }
                }
                lint {
                    abortOnError = false
                    checkReleaseBuilds = false
                }
                dependenciesDcl {
                    implementation("androidx.appcompat:appcompat:1.7.0")
                }
            }
        """

        expect:
        executer.noDeprecationChecks()
        succeeds(":projects", ":tasks", "--all")
        outputContains("lib:assembleStaging")

        /**
         * TODO: consider running an actual build with sources; for that, the Android SDK would be needed as well as some sample source files.
         */
    }
}
