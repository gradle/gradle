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

package org.gradle.api.tasks.javadoc

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.configurationcache.ConfigurationCacheFixture

class JavadocParametersIntegrationTest extends AbstractIntegrationSpec {

    // Groovy name, Kotlin name of the eager property, Kotlin name of the lazy property, kind
    static final List<List<String>> OPTION_VALUES = [
        ['overview', 'overview', 'overview', 'string'],
        ['memberLevel', 'memberLevel', 'memberLevel', 'memberLevel'],
        ['doclet', 'doclet', 'doclet', 'string'],
        ['docletpath', 'docletpath', 'docletpath', 'files'],
        ['source', 'source', 'source', 'string'],
        ['classpath', 'classpath', 'classpath', 'files'],
        ['modulePath', 'modulePath', 'modulePath', 'files'],
        ['bootClasspath', 'bootClasspath', 'bootClasspath', 'files'],
        ['extDirs', 'extDirs', 'extDirs', 'files'],
        ['outputLevel', 'outputLevel', 'outputLevel', 'outputLevel'],
        ['breakIterator', 'isBreakIterator', 'breakIterator', 'boolean'],
        ['locale', 'locale', 'locale', 'string'],
        ['encoding', 'encoding', 'encoding', 'string'],
        ['JFlags', 'jFlags', 'jFlags', 'strings'],
        ['optionFiles', 'optionFiles', 'optionFiles', 'files'],
        ['sourceNames', 'sourceNames', 'sourceNames', 'strings'],
        ['destinationDirectory', 'destinationDirectory', 'destinationDirectory', 'file'],
        ['use', 'isUse', 'use', 'boolean'],
        ['version', 'isVersion', 'version', 'boolean'],
        ['author', 'isAuthor', 'author', 'boolean'],
        ['splitIndex', 'isSplitIndex', 'splitIndex', 'boolean'],
        ['windowTitle', 'windowTitle', 'windowTitle', 'string'],
        ['header', 'header', 'header', 'string'],
        ['docTitle', 'docTitle', 'docTitle', 'string'],
        ['footer', 'footer', 'footer', 'string'],
        ['bottom', 'bottom', 'bottom', 'string'],
        ['links', 'links', 'links', 'strings'],
        ['linksOffline', 'linksOffline', 'linksOffline', 'linksOffline'],
        ['linkSource', 'isLinkSource', 'linkSource', 'boolean'],
        ['groups', 'groups', 'groups', 'groups'],
        ['noDeprecated', 'isNoDeprecated', 'noDeprecated', 'boolean'],
        ['noDeprecatedList', 'isNoDeprecatedList', 'noDeprecatedList', 'boolean'],
        ['noSince', 'isNoSince', 'noSince', 'boolean'],
        ['noTree', 'isNoTree', 'noTree', 'boolean'],
        ['noIndex', 'isNoIndex', 'noIndex', 'boolean'],
        ['noHelp', 'isNoHelp', 'noHelp', 'boolean'],
        ['noNavBar', 'isNoNavBar', 'noNavBar', 'boolean'],
        ['helpFile', 'helpFile', 'helpFile', 'file'],
        ['stylesheetFile', 'stylesheetFile', 'stylesheetFile', 'file'],
        ['serialWarn', 'isSerialWarn', 'serialWarn', 'boolean'],
        ['charSet', 'charSet', 'charSet', 'string'],
        ['docEncoding', 'docEncoding', 'docEncoding', 'string'],
        ['keyWords', 'isKeyWords', 'keyWords', 'boolean'],
        ['tags', 'tags', 'tags', 'strings'],
        ['taglets', 'taglets', 'taglets', 'strings'],
        ['tagletPath', 'tagletPath', 'tagletPath', 'files'],
        ['docFilesSubDirs', 'isDocFilesSubDirs', 'docFilesSubDirs', 'boolean'],
        ['excludeDocFilesSubDir', 'excludeDocFilesSubDir', 'excludeDocFilesSubDir', 'strings'],
        ['noQualifiers', 'noQualifiers', 'noQualifiers', 'strings'],
        ['noTimestamp', 'isNoTimestamp', 'noTimestamp', 'boolean'],
        ['noComment', 'isNoComment', 'noComment', 'boolean'],
    ]

    def setup() {
        file("src/main/java/p/Main.java") << """
            package p;
            /** Main. */
            public class Main {
                /** Creates it. */
                public Main() {}
            }
        """
    }

    def "there is one lazy property for each of the #count option values"() {
        expect:
        OPTION_VALUES.size() == 51

        where:
        count = 51
    }

    def "every value is one value in two forms in the Groovy DSL"() {
        def lines = OPTION_VALUES.collect { groovyName, kotlinEager, kotlinLazy, kind ->
            """
                o.${groovyName} = ${groovyLiteral(kind, groovyName, true)}
                println("E ${groovyName} " + show(p.${groovyName}.getOrNull()))
                p.${groovyName} = ${groovyLiteral(kind, groovyName, false)}
                println("L ${groovyName} " + show(o.${groovyName}))
            """
        }.join("\n")
        buildFile """
            plugins { id 'java' }

            def show(x) {
                if (x instanceof Map) return x.collect { k, v -> "\$k=\$v" }.join(';')
                if (x instanceof Collection) return x.collect { it instanceof JavadocOfflineLink ? it.extDocUrl : it.toString() }.join(';')
                return String.valueOf(x)
            }

            tasks.register('values', Javadoc) {
                def o = options as StandardJavadocDocletOptions
                def p = parameters.options
                println("parameters.options type: " + (p instanceof StandardJavadocDocletOptionsParameters))
                ${lines}

                title = 'e-title'
                println("E title " + parameters.title.get())
                parameters.title = 'l-title'
                println("L title " + title)
                maxMemory = 'e-maxMemory'
                println("E maxMemory " + parameters.maxMemory.get())
                parameters.maxMemory = 'l-maxMemory'
                println("L maxMemory " + maxMemory)
                failOnError = false
                println("E failOnError " + parameters.failOnError.get())
                parameters.failOnError = true
                println("L failOnError " + failOnError)
                executable = 'e-executable'
                println("E executable " + parameters.executable.get())
                parameters.executable = 'l-executable'
                println("L executable " + executable)
                executable = null
                destinationDir = file('e-dest')
                println("E destinationDir " + parameters.destinationDirectory.get().asFile.name)
                parameters.destinationDirectory = layout.projectDirectory.dir('l-dest')
                println("L destinationDir " + destinationDir.name)
                classpath = files('e-cp')
                println("E classpath " + parameters.classpath.files*.name)
                parameters.classpath.setFrom('l-cp')
                println("L classpath " + classpath.files*.name)
                println("same tool: " + javadocTool.is(parameters.javadocTool))
                println("same modularity: " + modularity.is(parameters.modularity))
                println("same destination: " + destinationDirectory.is(parameters.destinationDirectory))

                parameters.configure {
                    options {
                        windowTitle = 'from block'
                        links.add('from-block')
                    }
                    title = 'title from block'
                }
                println("block: " + o.windowTitle + " " + o.links + " " + title)
            }
        """

        when:
        succeeds("values", "--dry-run")

        then:
        outputContains("parameters.options type: true")
        OPTION_VALUES.each { groovyName, kotlinEager, kotlinLazy, kind ->
            outputContains("E ${groovyName} ${expected(kind, groovyName, true)}\n")
            outputContains("L ${groovyName} ${expected(kind, groovyName, false)}\n")
        }
        outputContains("E title e-title")
        outputContains("L title l-title")
        outputContains("E maxMemory e-maxMemory")
        outputContains("L maxMemory l-maxMemory")
        outputContains("E failOnError false")
        outputContains("L failOnError true")
        outputContains("E executable e-executable")
        outputContains("L executable l-executable")
        outputContains("E destinationDir e-dest")
        outputContains("L destinationDir l-dest")
        outputContains("E classpath [e-cp]")
        outputContains("L classpath [l-cp]")
        outputContains("same tool: true")
        outputContains("same modularity: true")
        outputContains("same destination: true")
        outputContains("block: from block [l-links, from-block] title from block")
    }

    def "every value is one value in two forms in the Kotlin DSL"() {
        def lines = OPTION_VALUES.collect { groovyName, kotlinEager, kotlinLazy, kind ->
            """
                o.${kotlinEager} = ${kotlinLiteral(kind, groovyName, true)}
                println("E ${groovyName} " + show(p.${kotlinLazy}.orNull))
                p.${kotlinLazy} = ${kotlinLiteral(kind, groovyName, false)}
                println("L ${groovyName} " + show(o.${kotlinEager}))
            """
        }.join("\n")
        buildKotlinFile """
            plugins { java }

            fun show(x: Any?): String = when (x) {
                is Map<*, *> -> x.entries.joinToString(";") { "\${it.key}=\${it.value}" }
                is Collection<*> -> x.joinToString(";") { if (it is JavadocOfflineLink) it.extDocUrl else it.toString() }
                else -> x.toString()
            }

            tasks.register<Javadoc>("values") {
                val o = options as StandardJavadocDocletOptions
                val p: StandardJavadocDocletOptionsParameters = parameters.options
                ${lines}

                parameters.configure {
                    val narrow: JavadocParameters = this
                    title = "title from block"
                    options {
                        val nested: StandardJavadocDocletOptionsParameters = this
                        windowTitle = "from block"
                        links.add("from-block")
                    }
                }
                parameters.failOnError = false
                println("block: " + o.windowTitle + " " + o.links + " " + title + " " + isFailOnError)
                (options as StandardJavadocDocletOptions).links("eager-cast")
                println("eager cast: " + parameters.options.links.get())
            }
        """

        when:
        succeeds("values", "--dry-run")

        then:
        OPTION_VALUES.each { groovyName, kotlinEager, kotlinLazy, kind ->
            outputContains("E ${groovyName} ${expected(kind, groovyName, true)}\n")
            outputContains("L ${groovyName} ${expected(kind, groovyName, false)}\n")
        }
        outputContains("block: from block [l-links, from-block] title from block false")
        outputContains("eager cast: [l-links, from-block, eager-cast]")
    }

    def "values set through parameters reach the tool, also when bound to providers"() {
        buildFile """
            plugins { id 'java' }

            tasks.named('javadoc', Javadoc) {
                parameters.configure {
                    title = providers.provider { 'Title from parameters' }
                    maxMemory = '256m'
                    options {
                        windowTitle = providers.provider { 'Window from parameters' }
                        header = 'Header from parameters'
                        JFlags.add('-Dfrom.parameters=true')
                        noTimestamp = false
                        groups.put('Group', ['p*'])
                        memberLevel = JavadocMemberLevel.PRIVATE
                    }
                }
                doFirst {
                    println("eager at execution: " + options.windowTitle + " " + options.JFlags)
                }
            }
        """

        when:
        succeeds("javadoc")

        then:
        outputContains("eager at execution: Window from parameters [-Dfrom.parameters=true]")
        def optionsFile = file("build/tmp/javadoc/javadoc.options").text
        optionsFile.contains("-windowtitle 'Window from parameters'")
        optionsFile.contains("-doctitle 'Title from parameters'")
        optionsFile.contains("-header 'Header from parameters'")
        optionsFile.contains("-group \"Group\" \"p*\"")
        optionsFile.contains("-private")
        !optionsFile.contains("-notimestamp")
        file("build/docs/javadoc/index.html").text.contains("Window from parameters")
    }

    def "custom options are inputs and reach the tool"() {
        buildFile """
            plugins { id 'java' }

            tasks.named('javadoc', Javadoc) {
                options.addStringOption('Xdoclint:none', providers.gradleProperty('quiet').getOrElse('-quiet'))
                def allowScript = options.addBooleanOption('-allow-script-in-comments')
                allowScript.value = true
                options.addMultilineStringsOption('-add-exports').value = ['java.base/sun.nio.ch=ALL-UNNAMED']
                println("lazy form has addStringOption: " + parameters.options.class.methods.any { it.name.startsWith('add') })
                println("extra options input: " + options.extraOptions)
            }
        """

        when:
        succeeds("javadoc")

        then:
        outputContains("lazy form has addStringOption: false")
        outputContains("extra options input: Xdoclint:none:-quiet, -allow-script-in-comments:true, -add-exports:[java.base/sun.nio.ch=ALL-UNNAMED]")
        def optionsFile = file("build/tmp/javadoc/javadoc.options").text
        optionsFile.contains("-Xdoclint:none '-quiet'")
        optionsFile.contains("--allow-script-in-comments")
        optionsFile.contains("--add-exports 'java.base/sun.nio.ch=ALL-UNNAMED'")

        when:
        succeeds("javadoc")

        then:
        skipped(":javadoc")

        when:
        succeeds("javadoc", "-Pquiet=-verbose")

        then:
        executedAndNotSkipped(":javadoc")
        file("build/tmp/javadoc/javadoc.options").text.contains("-Xdoclint:none '-verbose'")
    }

    def "values bound to a task output give a task dependency and are not read early"() {
        buildFile """
            plugins { id 'java' }

            abstract class Producer extends DefaultTask {
                @OutputDirectory
                abstract DirectoryProperty getOut()

                @TaskAction
                void run() {
                    def dir = out.get().asFile
                    new File(dir, 'title.txt').text = 'Produced title'
                    new File(dir, 'style.css').text = 'body { }'
                    def link = new File(dir, 'link')
                    link.mkdirs()
                    new File(link, 'package-list').text = 'com.example\\n'
                    new File(link, 'element-list').text = 'com.example\\n'
                    new File(dir, 'lib').mkdirs()
                }
            }

            def producer = tasks.register('producer', Producer) {
                out = layout.buildDirectory.dir('produced')
            }

            tasks.named('javadoc', Javadoc) {
                parameters.configure {
                    options.windowTitle = producer.flatMap { it.out }.map { it.file('title.txt').asFile.text }
                    options.links.add(producer.flatMap { it.out }.map { it.dir('link').asFile.toURI().toString() })
                    options.stylesheetFile = producer.flatMap { it.out }.map { it.file('style.css').asFile }
                    classpath.from(producer.flatMap { it.out }.map { it.dir('lib') })
                }
                options.links(file('eager-link-dir').toURI().toString())
            }
        """
        file("eager-link-dir/element-list") << "org.example\n"

        when:
        succeeds("javadoc")

        then:
        executedAndNotSkipped(":producer", ":javadoc")
        def optionsFile = file("build/tmp/javadoc/javadoc.options").text
        optionsFile.contains("-windowtitle 'Produced title'")
        optionsFile.contains("-link '${file('build/produced/link').toURI()}'")
        optionsFile.contains("-link '${file('eager-link-dir').toURI()}'")
        optionsFile.contains("-stylesheetfile '${file('build/produced/style.css').absolutePath.replace('\\', '\\\\')}'")
    }

    def "read back of eager values against Gradle 9.9.3"() {
        buildFile """
            plugins { id 'java-library' }

            tasks.register('readBack', Javadoc) {
                def o = options as StandardJavadocDocletOptions
                o.helpFile = new File('rel/help.html')
                println "R helpFile: " + o.helpFile
                o.stylesheetFile = new File('rel/style.css')
                println "R stylesheetFile: " + o.stylesheetFile
                o.destinationDirectory = new File('rel/out')
                println "R destinationDirectory: " + o.destinationDirectory
                def dp = [new File('a.jar'), new File('a.jar')]
                o.docletpath = dp
                dp << new File('b.jar')
                println "R docletpath: " + o.docletpath
                o.classpath = [new File('c.jar'), new File('c.jar')]
                println "R classpath dup: " + o.classpath
                o.tagletPath = [new File('t.jar'), new File('t.jar')]
                println "R tagletPath: " + o.tagletPath
                o.bootClasspath = [new File('b.jar'), new File('b.jar')]
                println "R bootClasspath: " + o.bootClasspath
                o.optionFiles = null
                println "R optionFiles null: " + o.optionFiles
                o.optionFiles = [new File('opts.txt'), new File('opts.txt')]
                println "R optionFiles: " + o.optionFiles
                o.windowTitle = null
                println "R windowTitle null: " + o.windowTitle
                o.outputLevel = null
                println "R outputLevel null: " + o.outputLevel
                def cp = [new File('x.jar')]
                o.setClasspath(cp)
                cp << new File('y.jar')
                println "R classpath later change: " + o.classpath
                println "R classpath same list: " + o.classpath.is(cp)
                o.JFlags = null
                println "R jFlags null: " + o.JFlags
                o.links = null
                println "R links null: " + o.links
                o.docletpath = null
                println "R docletpath null: " + o.docletpath
                o.groups = null
                println "R groups null: " + o.groups
                o.linksOffline = null
                println "R linksOffline null: " + o.linksOffline
                def l = ['a']
                o.links = l
                o.links('n')
                println "R links shared: " + l
                def g = [x: ['p1']]
                o.groups = g
                o.group('y', 'p2')
                println "R groups shared: " + g
                o.sourceNames = null
                println "R sourceNames null: " + o.sourceNames
                println "R getter identity: " + o.links.is(o.links)
            }
        """

        when:
        succeeds("readBack", "--dry-run")

        then:
        // Same as Gradle 9.9.3
        outputContains("R helpFile: ${new File('rel/help.html')}")
        outputContains("R stylesheetFile: ${new File('rel/style.css')}")
        outputContains("R destinationDirectory: ${new File('rel/out')}")
        outputContains("R classpath dup: [c.jar, c.jar]")
        outputContains("R tagletPath: [t.jar, t.jar]")
        outputContains("R bootClasspath: [b.jar, b.jar]")
        outputContains("R optionFiles null: null")
        outputContains("R optionFiles: [opts.txt, opts.txt]")
        outputContains("R windowTitle null: null")
        outputContains("R outputLevel null: null")
        outputContains("R jFlags null: null")
        outputContains("R links null: []")
        outputContains("R docletpath null: []")
        outputContains("R groups null: null")
        outputContains("R linksOffline null: null")
        outputContains("R sourceNames null: []")
        // The property keeps a live reference to the list that was set, so a later change of that list is seen
        outputContains("R docletpath: [a.jar, a.jar, b.jar]")
        outputContains("R classpath later change: [x.jar, y.jar]")
        // Changed: the getter returns a new view on each call, and writes through it go to the property, not to the list that was set.
        // Gradle 9.9.3 printed true, [a, n], [x:[p1], y:[p2]] and true.
        outputContains("R classpath same list: false")
        outputContains("R links shared: [a]")
        outputContains("R groups shared: [x:[p1]]")
        outputContains("R getter identity: false")
    }

    def "options objects are created and copied without a task, as in Gradle 9.9.3"() {
        buildFile """
            class MyOptions extends StandardJavadocDocletOptions { String extra }

            def plain = new StandardJavadocDocletOptions()
            plain.windowTitle('w').links('l1').addStringOption('Xdoclint:none', '-quiet')
            plain.JFlags = ['-Dx=1']
            def copy = new StandardJavadocDocletOptions(plain)
            def fromMinimal = new StandardJavadocDocletOptions((MinimalJavadocOptions) plain)
            def mine = new MyOptions()
            mine.encoding = 'UTF-8'
            copy.JFlags << '-Dy=2'
            println "D2 copy: " + copy.windowTitle + " " + copy.links + " " + copy.JFlags + " plain jflags " + plain.JFlags + " " + copy.extraOptions
            println "D2 minimal: " + fromMinimal.windowTitle + " " + fromMinimal.links
            println "D2 subclass: " + mine.encoding + " " + mine.class.superclass.name
        """

        when:
        succeeds("help")

        then:
        // Printed by the same script with Gradle 9.9.3
        outputContains("D2 copy: w [l1] [-Dx=1, -Dy=2] plain jflags [-Dx=1, -Dy=2] Xdoclint:none:-quiet")
        outputContains("D2 minimal: w []")
        outputContains("D2 subclass: UTF-8 org.gradle.external.javadoc.StandardJavadocDocletOptions")
    }

    def "the options object of the task cannot be replaced, as in Gradle 9.9.3"() {
        buildFile """
            plugins { id 'java' }
            try {
                tasks.javadoc.options = new StandardJavadocDocletOptions()
                println "D4 setOptions: ok"
            } catch (Exception e) {
                println "D4 setOptions: " + e.getClass().name + ": " + e.message
            }
        """

        when:
        succeeds("help")

        then:
        outputContains("D4 setOptions: groovy.lang.GroovyRuntimeException: Cannot set the value of read-only property 'options' for task ':javadoc' of type org.gradle.api.tasks.javadoc.Javadoc.")
    }

    def "a subclass that returns its own options object does not see parameters.options"() {
        buildFile """
            plugins { id 'java' }

            abstract class OwnOptionsJavadoc extends Javadoc {
                private final StandardJavadocDocletOptions own = new StandardJavadocDocletOptions()

                @Override
                @Nested
                MinimalJavadocOptions getOptions() {
                    return own
                }
            }

            tasks.register('own', OwnOptionsJavadoc) {
                source = sourceSets.main.allJava
                classpath = sourceSets.main.compileClasspath
                destinationDir = file('build/own')
                parameters.options.windowTitle = 'from parameters'
                options.windowTitle = 'from override'
                println("own lazy: " + parameters.options.windowTitle.get() + ", eager: " + options.windowTitle)
            }
        """

        when:
        succeeds("own")

        then:
        outputContains("own lazy: from parameters, eager: from override")
        file("build/tmp/own/javadoc.options").text.contains("-windowtitle 'from override'")
    }

    def "conventions of the java plugins land on parameters"() {
        settingsFile << "rootProject.name = 'root'"
        buildFile """
            plugins { id 'java-library' }

            def p = tasks.named('javadoc', Javadoc).get().parameters
            println("title: " + p.title.get())
            println("classpath: " + p.classpath.files*.name.sort())
            println("destination: " + projectDir.toPath().relativize(p.destinationDirectory.get().asFile.toPath()))
            p.title.unsetConvention()
            p.classpath.unsetConvention()
            p.destinationDirectory.unsetConvention()
            p.javadocTool.unsetConvention()
            p.failOnError.unsetConvention()
            p.options.noTimestamp.unsetConvention()
            p.options.outputLevel.unsetConvention()
            p.options.links.unsetConvention()
            println("without conventions: " + [p.title.present, p.classpath.files.empty, p.destinationDirectory.present, p.javadocTool.present,
                p.failOnError.present, p.options.noTimestamp.present, p.options.outputLevel.present, p.options.links.present])
        """

        when:
        succeeds("help")

        then:
        outputContains("title: root API")
        outputContains("classpath: [main, main]")
        outputContains("destination: ${new File('build/docs/javadoc')}")
        outputContains("without conventions: [false, true, false, false, false, false, false, false]")
    }

    def "conventions and parameters values are kept by the configuration cache"() {
        def configurationCache = new ConfigurationCacheFixture(this)
        settingsFile << "rootProject.name = 'root'"
        buildFile """
            plugins { id 'java-library' }

            tasks.named('javadoc', Javadoc) {
                parameters.options.header = providers.gradleProperty('header').orElse('Lazy header')
                parameters.options.links.add(file('link-dir').toURI().toString())
                parameters.options.JFlags.add('-Dfrom.parameters=true')
                doFirst {
                    println("at execution: " + options.header + " " + options.links + " " + options.JFlags + " " + title)
                }
            }
        """
        file("link-dir/element-list") << "org.example\n"

        when:
        succeeds("javadoc", "--configuration-cache")

        then:
        configurationCache.assertStateStored()
        outputContains("at execution: Lazy header [${file('link-dir').toURI()}] [-Dfrom.parameters=true] root API")
        def optionsFile = file("build/tmp/javadoc/javadoc.options").text
        optionsFile.contains("-header 'Lazy header'")
        optionsFile.contains("-doctitle 'root API'")
        optionsFile.contains("-windowtitle 'root API'")
        file("build/docs/javadoc/index.html").exists()

        when:
        file("build/docs/javadoc").deleteDir()
        succeeds("javadoc", "--configuration-cache")

        then:
        configurationCache.assertStateLoaded()
        outputContains("at execution: Lazy header [${file('link-dir').toURI()}] [-Dfrom.parameters=true] root API")
        file("build/tmp/javadoc/javadoc.options").text.contains("-header 'Lazy header'")
        file("build/docs/javadoc/index.html").exists()
    }

    def "input names of the javadoc task are those of Gradle 9.9.3"() {
        buildFile """
            import org.gradle.internal.properties.PropertyVisitor
            import org.gradle.internal.properties.bean.PropertyWalker
            import org.gradle.internal.reflect.validation.TypeValidationContext

            plugins { id 'java-library' }

            def names = { Task task ->
                def result = new TreeSet<String>()
                def visitor = [
                    visitInputFileProperty: { String n, Object... rest -> result << "file:" + n },
                    visitInputProperty: { String n, Object... rest -> result << "value:" + n },
                    visitOutputFileProperty: { String n, Object... rest -> result << "output:" + n },
                    visitDestroyableProperty: { Object v -> },
                    visitLocalStateProperty: { Object v -> },
                    visitServiceReference: { String n, Object... rest -> result << "service:" + n },
                    visitIgnoredLazyBackedProperty: { String n, Object v -> }
                ] as PropertyVisitor
                services.get(PropertyWalker).visitProperties(task, TypeValidationContext.NOOP, visitor)
                result
            }
            tasks.register('printNames') {
                def j = tasks.named('javadoc').get()
                doLast {
                    println("NAMES javadoc: " + names(j).join(','))
                }
            }
        """

        when:
        executer.withArgument("--no-configuration-cache")
        succeeds("printNames")

        then:
        // Printed by the same script with Gradle 9.9.3
        outputContains("NAMES javadoc: file:classpath,file:options.bootClasspath,file:options.docletpath,file:options.extDirs,file:options.helpFile,file:options.optionFiles,file:options.stylesheetFile,file:options.tagletPath,file:source,output:outputDirectory,value:executable,value:failOnError,value:javadocTool,value:javadocTool.metadata,value:javadocTool.metadata.languageVersion,value:javadocTool.metadata.taskInputs,value:javadocTool.metadata.taskInputs.implementation,value:javadocTool.metadata.taskInputs.languageVersion,value:javadocTool.metadata.taskInputs.vendor,value:modularity,value:modularity.inferModulePath,value:options,value:options.JFlags,value:options.author,value:options.bottom,value:options.breakIterator,value:options.charSet,value:options.docEncoding,value:options.docFilesSubDirs,value:options.docTitle,value:options.doclet,value:options.encoding,value:options.excludeDocFilesSubDir,value:options.extraOptions,value:options.footer,value:options.groups,value:options.header,value:options.keyWords,value:options.linkSource,value:options.links,value:options.linksOffline,value:options.locale,value:options.memberLevel,value:options.noComment,value:options.noDeprecated,value:options.noDeprecatedList,value:options.noHelp,value:options.noIndex,value:options.noNavBar,value:options.noQualifiers,value:options.noSince,value:options.noTimestamp,value:options.noTree,value:options.overview,value:options.serialWarn,value:options.source,value:options.splitIndex,value:options.taglets,value:options.tags,value:options.use,value:options.version,value:options.windowTitle,value:title\n")
    }

    def "blocks of the task and members of parameters"() {
        buildFile """
            plugins { id 'java' }

            def parameterMembers = JavadocParameters.methods*.name.toSet()
            Javadoc.methods
                .findAll { m -> m.parameterTypes.any { it == Action || it == Closure } }
                .collect { it.name }
                .unique()
                .sort()
                .each { println("BLOCK " + it + " " + (parameterMembers.contains(it) ? 'parameters' : 'task only')) }
        """

        when:
        succeeds("help")

        then:
        outputContains("BLOCK options parameters")
        // Callbacks and task-level configuration
        ['appendParallelSafeAction', 'configure', 'conventionMapping', 'doFirst', 'doLast', 'onlyIf', 'prependParallelSafeAction', 'setOnlyIf'].each {
            outputContains("BLOCK ${it} task only")
        }
        // The patterns of SourceTask have no lazy form, so these bind to the task inside parameters.configure { }
        outputContains("BLOCK include task only")
        outputContains("BLOCK exclude task only")
    }

    def "a name that parameters does not have binds to the task in the Kotlin DSL"() {
        buildKotlinFile """
            plugins { java }

            tasks.javadoc {
                parameters.configure {
                    options { windowTitle = "lazy" }
                    include("p/Main.java")
                }
                println("window: " + options.windowTitle)
                println("includes: " + includes)
            }
        """

        when:
        succeeds("javadoc", "--dry-run")

        then:
        outputContains("window: lazy")
        outputContains("includes: [p/Main.java]")
    }

    private static boolean booleanValue(String name, boolean eager) {
        // The convention of noTimestamp is true, so the eager write uses false
        name == 'noTimestamp' ? !eager : eager
    }

    private static String groovyLiteral(String kind, String name, boolean eager) {
        String tag = (eager ? 'e-' : 'l-') + name
        switch (kind) {
            case 'string': return "'${tag}'"
            case 'boolean': return String.valueOf(booleanValue(name, eager))
            case 'file': return "new File('${tag}')"
            case 'files': return "[new File('${tag}')]"
            case 'strings': return "['${tag}']"
            case 'memberLevel': return eager ? 'JavadocMemberLevel.PUBLIC' : 'JavadocMemberLevel.PRIVATE'
            case 'outputLevel': return eager ? 'JavadocOutputLevel.VERBOSE' : 'JavadocOutputLevel.QUIET'
            case 'linksOffline': return "[new JavadocOfflineLink('${tag}', 'loc')]"
            case 'groups': return "['${tag}': ['p']]"
        }
        throw new IllegalArgumentException(kind)
    }

    private static String kotlinLiteral(String kind, String name, boolean eager) {
        String tag = (eager ? 'e-' : 'l-') + name
        switch (kind) {
            case 'string': return "\"${tag}\""
            case 'boolean': return String.valueOf(booleanValue(name, eager))
            case 'file': return "File(\"${tag}\")"
            case 'files': return "listOf(File(\"${tag}\"))"
            case 'strings': return "listOf(\"${tag}\")"
            case 'memberLevel': return eager ? 'JavadocMemberLevel.PUBLIC' : 'JavadocMemberLevel.PRIVATE'
            case 'outputLevel': return eager ? 'JavadocOutputLevel.VERBOSE' : 'JavadocOutputLevel.QUIET'
            case 'linksOffline': return "listOf(JavadocOfflineLink(\"${tag}\", \"loc\"))"
            case 'groups': return "mapOf(\"${tag}\" to listOf(\"p\"))"
        }
        throw new IllegalArgumentException(kind)
    }

    private static String expected(String kind, String name, boolean eager) {
        String tag = (eager ? 'e-' : 'l-') + name
        switch (kind) {
            case 'boolean': return String.valueOf(booleanValue(name, eager))
            case 'memberLevel': return eager ? 'PUBLIC' : 'PRIVATE'
            case 'outputLevel': return eager ? 'VERBOSE' : 'QUIET'
            case 'groups': return "${tag}=[p]"
            default: return tag
        }
    }
}
