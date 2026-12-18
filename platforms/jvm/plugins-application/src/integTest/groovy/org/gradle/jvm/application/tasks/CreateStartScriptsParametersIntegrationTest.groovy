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

package org.gradle.jvm.application.tasks

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.configurationcache.ConfigurationCacheFixture

class CreateStartScriptsParametersIntegrationTest extends AbstractIntegrationSpec {

    static final String NAMES = """
        import org.gradle.internal.properties.PropertyVisitor
        import org.gradle.internal.properties.bean.PropertyWalker
        import org.gradle.internal.reflect.validation.TypeValidationContext

        def names = { Task task ->
            def result = new TreeSet<String>()
            def visitor = [
                visitInputFileProperty: { String n, Object... rest -> result << "file:" + n },
                visitInputProperty: { String n, Object... rest -> result << "value:" + n },
                visitOutputFileProperty: { String n, Object... rest -> result << "output:" + n },
                visitDestroyableProperty: { Object v -> result << "destroys" },
                visitLocalStateProperty: { Object v -> result << "localState" },
                visitServiceReference: { String n, Object... rest -> result << "service:" + n },
                visitIgnoredLazyBackedProperty: { String n, Object v -> }
            ] as PropertyVisitor
            services.get(PropertyWalker).visitProperties(task, TypeValidationContext.NOOP, visitor)
            result
        }
    """

    private static final String PRODUCER = """
        abstract class Producer extends DefaultTask {
            @Input abstract Property<String> getText()
            @OutputFile abstract RegularFileProperty getOutputFile()
            @TaskAction void produce() { outputFile.get().asFile.text = text.get() }
        }
        def producer = tasks.register('producer', Producer) {
            text = 'produced'
            outputFile = layout.buildDirectory.file('produced.jar')
        }
    """

    def setup() {
        file("src/main/java/Main.java") << "public class Main { public static void main(String[] args) { } }"
    }

    def "CreateStartScripts values are one value in two forms in the Groovy DSL"() {
        buildFile """
            import org.gradle.jvm.application.scripts.*

            class FixedScript implements ScriptGenerator {
                void generateScript(JavaAppStartScriptGenerationDetails details, Writer destination) {
                    destination.write("custom " + details.applicationName)
                }
            }

            tasks.register('scripts', CreateStartScripts) {
                parameters.configure {
                    applicationName = 'lazyApp'
                    optsEnvironmentVar = 'LAZY_OPTS'
                    executableDir = 'lazybin'
                    defaultJvmOpts.add('-Dlazy=1')
                    classpath.from('libs/a.jar')
                    mainClass = 'Main'
                    gitRef = 'abc'
                    modularity { inferModulePath = false }
                    outputDirectory = layout.buildDirectory.dir('scripts')
                }
                println("parameters type: " + (parameters instanceof CreateStartScriptsParameters))
                println("eager: " + [applicationName, optsEnvironmentVar, executableDir, defaultJvmOpts, classpath.files*.name, mainClass.get(), gitRef.get(), modularity.inferModulePath.get()])
                println("unixScript: " + unixScript.name + " " + windowsScript.name + " " + outputDir.name)
                println("same objects: " + [mainClass.is(parameters.mainClass), gitRef.is(parameters.gitRef), modularity.is(parameters.modularity), outputDirectory.is(parameters.outputDirectory), unixScriptFile.is(parameters.unixScriptFile), windowsScriptFile.is(parameters.windowsScriptFile), mainModule.is(parameters.mainModule)])
                println("same generator: " + unixStartScriptGenerator.is(parameters.unixStartScriptGenerator.get()))

                applicationName = 'eagerApp'
                optsEnvironmentVar = null
                executableDir = 'bin'
                defaultJvmOpts = ['-Deager=1']
                classpath = files('libs/b.jar')
                windowsStartScriptGenerator = new FixedScript()
                println("lazy: " + [parameters.applicationName.get(), parameters.optsEnvironmentVar.orNull, parameters.executableDir.get(), parameters.defaultJvmOpts.get(), parameters.classpath.files*.name])
                println("opts derived: " + optsEnvironmentVar)
                println("lazy generator: " + (parameters.windowsStartScriptGenerator.get() instanceof FixedScript))
            }
        """

        when:
        succeeds("scripts")

        then:
        outputContains("parameters type: true")
        outputContains("eager: [lazyApp, LAZY_OPTS, lazybin, [-Dlazy=1], [a.jar], Main, abc, false]")
        outputContains("unixScript: lazyApp lazyApp.bat scripts")
        outputContains("same objects: [true, true, true, true, true, true, true]")
        outputContains("same generator: true")
        outputContains("lazy: [eagerApp, null, bin, [-Deager=1], [b.jar]]")
        outputContains("opts derived: EAGER_APP_OPTS")
        outputContains("lazy generator: true")
        def unix = file("build/scripts/eagerApp").text
        unix.contains("EAGER_APP_OPTS")
        unix.contains('"-Deager=1"')
        unix.contains('$APP_HOME/lib/b.jar')
        file("build/scripts/eagerApp.bat").text == "custom eagerApp"
    }

    def "CreateStartScripts values are one value in two forms in the Kotlin DSL"() {
        buildKotlinFile """
            tasks.register<CreateStartScripts>("scripts") {
                parameters.configure {
                    applicationName = "lazyApp"
                    defaultJvmOpts.add("-Dlazy=1")
                    classpath.from("libs/a.jar")
                    mainClass = "Main"
                    modularity { inferModulePath = false }
                    outputDirectory = layout.buildDirectory.dir("scripts")
                }
                val typed: CreateStartScriptsParameters = parameters
                println("eager: " + listOf(applicationName, defaultJvmOpts, classpath!!.files.map { it.name }, modularity.inferModulePath.get()))
                applicationName = "eagerApp"
                executableDir = "tools"
                println("lazy: " + listOf(typed.applicationName.get(), typed.executableDir.get()))
            }
        """

        when:
        succeeds("scripts")

        then:
        outputContains("eager: [lazyApp, [-Dlazy=1], [a.jar], false]")
        outputContains("lazy: [eagerApp, tools]")
        file("build/scripts/eagerApp").exists()
        file("build/scripts/eagerApp.bat").exists()
    }

    def "classpath bound to a task output gives the dependency"() {
        buildFile """
            ${PRODUCER}
            tasks.register('scripts', CreateStartScripts) {
                applicationName = 'app'
                parameters.mainClass = 'Main'
                parameters.classpath.from(producer)
                parameters.outputDirectory = layout.buildDirectory.dir('scripts')
            }
        """

        when:
        succeeds("scripts")

        then:
        executedAndNotSkipped(":producer", ":scripts")
        file("build/scripts/app").text.contains('$APP_HOME/lib/produced.jar')
    }

    def "the application plugin sets conventions on the parameters of startScripts"() {
        settingsFile << "rootProject.name = 'app'"
        buildFile """
            plugins { id 'application' }
            application {
                mainClass = 'Main'
                applicationDefaultJvmArgs = ['-Ddefault=1']
            }
            def startScripts = tasks.named('startScripts').get()
            def p = startScripts.parameters
            println("parameters type: " + (p instanceof CreateStartScriptsParameters))
            println("conventions: " + [p.applicationName.get(), p.executableDir.get(), p.defaultJvmOpts.get(), p.outputDirectory.get().asFile.name, p.modularity.inferModulePath.get()])
            application.applicationName = 'renamed'
            application.executableDir = 'tools'
            println("follows the extension: " + [p.applicationName.get(), startScripts.applicationName, p.executableDir.get(), p.unixScriptFile.get().asFile.name])
            p.applicationName = 'mine'
            println("user value wins: " + startScripts.applicationName)
            p.applicationName.unset()
            println("after unset: " + startScripts.applicationName)
            p.mainClass.unset()
            p.classpath.unset()
            println("explicit values: " + [p.mainClass.orNull, p.classpath.files.size()])
        """

        when:
        succeeds("help")

        then:
        outputContains("parameters type: true")
        outputContains("conventions: [app, bin, [-Ddefault=1], scripts, true]")
        outputContains("follows the extension: [renamed, renamed, tools, renamed]")
        outputContains("user value wins: mine")
        outputContains("after unset: renamed")
        // The plugin sets these as explicit values, as on master, not as conventions
        outputContains("explicit values: [null, 0]")
    }

    def "values set through parameters are stored in and reused from the configuration cache"() {
        def configurationCache = new ConfigurationCacheFixture(this)
        settingsFile << "rootProject.name = 'app'"
        buildFile """
            plugins { id 'application' }
            application { mainClass = 'Main' }
            tasks.named('startScripts', CreateStartScripts) {
                parameters.configure {
                    applicationName = providers.gradleProperty('appName')
                    defaultJvmOpts.add('-Dcached=1')
                }
            }
        """

        when:
        succeeds("startScripts", "--configuration-cache", "-PappName=cached")

        then:
        configurationCache.assertStateStored()
        file("build/scripts/cached").text.contains('"-Dcached=1"')
        file("build/scripts/cached").text.contains('$APP_HOME/lib/app.jar')

        when:
        file("build/scripts").deleteDir()
        succeeds("startScripts", "--configuration-cache", "-PappName=cached")

        then:
        configurationCache.assertStateLoaded()
        file("build/scripts/cached").text.contains('"-Dcached=1"')
        file("build/scripts/cached.bat").exists()
    }

    def "input names of startScripts are those of Gradle 9"() {
        buildFile """
            ${NAMES}
            apply plugin: 'application'
            application { mainClass = 'Main' }
            tasks.register('printNames') {
                def t = tasks.named('startScripts').get()
                doLast { println("NAMES startScripts: " + names(t).join(',')) }
            }
        """

        when:
        executer.withArgument("--no-configuration-cache")
        succeeds("printNames")

        then:
        // Printed by the same script with Gradle 9.9.3, minus exitEnvironmentVar, which Gradle 10 removed
        outputContains('NAMES startScripts: file:classpath,file:unixStartScriptGenerator.template.inputFiles,file:windowsStartScriptGenerator.template.inputFiles,output:outputDirectory,value:applicationName,value:defaultJvmOpts,value:executableDir,value:gitRef,value:mainClass,value:mainModule,value:modularity,value:modularity.inferModulePath,value:optsEnvironmentVar,value:relativeClasspath,value:unixStartScriptGenerator,value:unixStartScriptGenerator.template,value:unixStartScriptGenerator.template.inputProperties,value:windowsStartScriptGenerator,value:windowsStartScriptGenerator.template,value:windowsStartScriptGenerator.template.inputProperties')
    }
}
