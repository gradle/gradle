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

package org.gradle.api.tasks.bundling

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.configurationcache.ConfigurationCacheFixture
import org.gradle.test.fixtures.archive.JarTestFixture
import org.gradle.test.fixtures.archive.ZipTestFixture

import java.util.zip.ZipEntry
import java.util.zip.ZipFile

class ArchiveParametersIntegrationTest extends AbstractIntegrationSpec {

    def setup() {
        settingsFile << "rootProject.name = 'root'"
    }

    def "a value is one value in two forms in the Groovy DSL"() {
        buildFile """
            plugins { id 'base' }

            tasks.register('myWar', War) {
                parameters.configure {
                    preserveFileTimestamps = true
                    reproducibleFileOrder = false
                    entryCompression = ZipEntryCompression.STORED
                    zip64 = true
                    metadataCharset = 'ISO-8859-1'
                    manifestContentCharset = 'UTF-16'
                    classpath.from('lazy.jar')
                    webXmlFile = file('lazy-web.xml')
                }
                println("eager: " + [preserveFileTimestamps, reproducibleFileOrder, entryCompression, zip64, metadataCharset, manifestContentCharset, classpath.files*.name, webXml.name].join(' '))

                preserveFileTimestamps = false
                reproducibleFileOrder = true
                entryCompression = ZipEntryCompression.DEFLATED
                zip64 = false
                metadataCharset = 'US-ASCII'
                manifestContentCharset = 'UTF-8'
                classpath = files('eager.jar')
                webXml = file('eager-web.xml')
                println("lazy: " + [parameters.preserveFileTimestamps.get(), parameters.reproducibleFileOrder.get(), parameters.entryCompression.get(), parameters.zip64.get(), parameters.metadataCharset.get(), parameters.manifestContentCharset.get(), parameters.classpath.files*.name, parameters.webXmlFile.get().asFile.name].join(' '))

                classpath('added.jar')
                println("added: " + parameters.classpath.files*.name)
            }
        """

        when:
        succeeds("myWar", "--dry-run")

        then:
        outputContains("eager: true false STORED true ISO-8859-1 UTF-16 [lazy.jar] lazy-web.xml")
        outputContains("lazy: false true DEFLATED false US-ASCII UTF-8 [eager.jar] eager-web.xml")
        outputContains("added: [eager.jar, added.jar]")
    }

    def "a value is one value in two forms in the Kotlin DSL"() {
        buildKotlinFile """
            plugins { base }

            tasks.register<War>("myWar") {
                parameters.configure {
                    val narrow: WarParameters = this
                    preserveFileTimestamps = true
                    reproducibleFileOrder = false
                    entryCompression = ZipEntryCompression.STORED
                    zip64 = true
                    metadataCharset = "ISO-8859-1"
                    manifestContentCharset = "UTF-16"
                    classpath.from("lazy.jar")
                    webXmlFile = layout.projectDirectory.file("lazy-web.xml")
                }
                println("eager: " + listOf(isPreserveFileTimestamps, isReproducibleFileOrder, entryCompression, isZip64, metadataCharset, manifestContentCharset, classpath!!.files.map { it.name }, webXml!!.name).joinToString(" "))

                isPreserveFileTimestamps = false
                isReproducibleFileOrder = true
                entryCompression = ZipEntryCompression.DEFLATED
                isZip64 = false
                // A nullable getter with a non-null setter is a val in Kotlin, as in Gradle 9.9.3
                setMetadataCharset("US-ASCII")
                manifestContentCharset = "UTF-8"
                setClasspath(files("eager.jar"))
                webXml = file("eager-web.xml")
                println("lazy: " + listOf(parameters.preserveFileTimestamps.get(), parameters.reproducibleFileOrder.get(), parameters.entryCompression.get(), parameters.zip64.get(), parameters.metadataCharset.get(), parameters.manifestContentCharset.get(), parameters.classpath.files.map { it.name }, parameters.webXmlFile.get().asFile.name).joinToString(" "))

                parameters.zip64 = true
                println("without block: " + isZip64)
            }
        """

        when:
        succeeds("myWar", "--dry-run")

        then:
        outputContains("eager: true false STORED true ISO-8859-1 UTF-16 [lazy.jar] lazy-web.xml")
        outputContains("lazy: false true DEFLATED false US-ASCII UTF-8 [eager.jar] eager-web.xml")
        outputContains("without block: true")
    }

    def "type defaults and plugin conventions are on the parameters object"() {
        buildFile """
            plugins { id 'war' }
            version = '1.0'

            tasks.register('myZip', Zip)
            tasks.register('myJar', Jar)

            def describe = { task ->
                def p = task.parameters
                [p.archiveFileName.get(), p.destinationDirectory.get().asFile.name, p.preserveFileTimestamps.get(), p.reproducibleFileOrder.get(),
                 p.entryCompression.get(), p.zip64.get(), p.metadataCharset.getOrNull()].join(' ')
            }
            println("zip: " + describe(tasks.myZip))
            println("jar: " + describe(tasks.myJar) + " " + tasks.myJar.parameters.manifestContentCharset.get())
            println("war: " + describe(tasks.war) + " " + tasks.war.parameters.webAppDirectory.get().asFile.name)
        """

        when:
        succeeds("help")

        then:
        outputContains("zip: root-1.0.zip distributions false true DEFLATED false null")
        outputContains("jar: root-1.0.jar libs false true DEFLATED false UTF-8 UTF-8")
        outputContains("war: root-1.0.war libs false true DEFLATED false UTF-8 webapp")
    }

    def "properties that are lazy today are the same object on the task and in parameters"() {
        buildFile """
            plugins { id 'war' }

            def war = tasks.war
            def p = war.parameters
            def same = [
                archiveFileName: war.archiveFileName.is(p.archiveFileName),
                archiveFile: war.archiveFile.is(p.archiveFile),
                destinationDirectory: war.destinationDirectory.is(p.destinationDirectory),
                archiveBaseName: war.archiveBaseName.is(p.archiveBaseName),
                archiveAppendix: war.archiveAppendix.is(p.archiveAppendix),
                archiveVersion: war.archiveVersion.is(p.archiveVersion),
                archiveExtension: war.archiveExtension.is(p.archiveExtension),
                archiveClassifier: war.archiveClassifier.is(p.archiveClassifier),
                reproducibleFileTimestamp: war.reproducibleFileTimestamp.is(p.reproducibleFileTimestamp),
                filePermissions: war.filePermissions.is(p.filePermissions),
                dirPermissions: war.dirPermissions.is(p.dirPermissions),
                webXmlFile: war.webXmlFile.is(p.webXmlFile),
                webAppDirectory: war.webAppDirectory.is(p.webAppDirectory),
                manifest: war.manifest.is(p.manifest),
            ]
            println("same: " + same.findAll { !it.value }.keySet())
        """

        when:
        succeeds("help")

        then:
        outputContains("same: []")
    }

    def "metaInf and webInf in parameters configure the copy spec of the task"() {
        file("licenses/LICENSE.txt") << "license"
        file("eager-meta/EAGER.txt") << "eager"
        file("extra/extra.txt") << "extra"
        file("web/index.html") << "index"
        buildFile """
            plugins { id 'base' }

            tasks.register('myWar', War) {
                destinationDirectory = layout.buildDirectory.dir('out')
                archiveFileName = 'my.war'
                from('web')
                parameters.configure {
                    metaInf { from('licenses') }
                    webInf {
                        from('extra')
                        into('more')
                    }
                }
                metaInf { from('eager-meta') }
                println("same instance: " + parameters.metaInf.is(metaInf))
                println("same instance on the eager side: " + metaInf.is(metaInf))
            }
        """

        when:
        succeeds("myWar")

        then:
        outputContains("same instance: false")
        outputContains("same instance on the eager side: false")
        def war = new JarTestFixture(file("build/out/my.war"))
        war.hasDescendants("index.html", "META-INF/LICENSE.txt", "META-INF/EAGER.txt", "WEB-INF/more/extra.txt")

        when:
        file("build/out/my.war").delete()
        succeeds("myWar")

        then:
        new JarTestFixture(file("build/out/my.war")).hasDescendants("index.html", "META-INF/LICENSE.txt", "META-INF/EAGER.txt", "WEB-INF/more/extra.txt")
    }

    def "metaInf in parameters configures the copy spec of the task in the Kotlin DSL"() {
        file("licenses/LICENSE.txt") << "license"
        buildKotlinFile """
            plugins { base }

            tasks.register<Jar>("myJar") {
                destinationDirectory = layout.buildDirectory.dir("out")
                archiveFileName = "my.jar"
                parameters.configure {
                    val narrow: JarParameters = this
                    metadataCharset = "UTF-8"
                    metaInf {
                        val spec: CopySpec = this
                        from("licenses")
                    }
                }
            }
        """

        when:
        succeeds("myJar")

        then:
        new JarTestFixture(file("build/out/my.jar")).hasDescendants("META-INF/LICENSE.txt")
    }

    def "an output read through parameters carries its producer: #taskType"() {
        file("src/main/java/Main.java") << "public class Main {}"
        buildFile """
            plugins { id 'war' }

            def producer = ${producer}
            tasks.register('consumer') {
                def location = producer.flatMap { it.parameters.archiveFile }
                inputs.files(location)
                doLast {
                    println("consumed: " + location.get().asFile.name)
                }
            }
        """

        when:
        succeeds("consumer")

        then:
        executed(":${taskName}", ":consumer")
        outputContains("consumed: ${archiveName}")

        when:
        succeeds("consumer")

        then:
        outputContains("consumed: ${archiveName}")

        where:
        taskType | taskName | producer                                                      | archiveName
        "Zip"    | "myZip"  | "tasks.register('myZip', Zip) { from('src') }"                | "root.zip"
        "Jar"    | "jar"    | "tasks.named('jar', Jar)"                                     | "root.jar"
        "War"    | "war"    | "tasks.named('war', War)"                                     | "root.war"
    }

    def "a mapped read of the archive file through parameters at configuration time fails as through the task"() {
        buildFile """
            plugins { id 'base' }

            def zip = tasks.register('myZip', Zip) { archiveFileName = 'my.zip' }
            println("parameters: " + zip.get().parameters.archiveFile.map { it.asFile.name }.get())
        """

        when:
        fails("help")

        then:
        // Gradle 9.9.3 gives the same failure for zip.get().archiveFile
        failure.assertHasCause("Querying the mapped value of task ':myZip' property 'archiveFile' before task ':myZip' has completed is not supported.")
    }

    def "the manifest in parameters is the manifest of the task and follows setManifest"() {
        file("src/main/java/Main.java") << "public class Main {}"
        buildFile """
            plugins { id 'java' }

            tasks.named('jar', Jar) {
                parameters.configure {
                    manifest {
                        attributes('From-Parameters': providers.provider { 'yes' })
                    }
                }
                manifest { attributes('From-Task': 'yes') }
                println("same before: " + parameters.manifest.is(manifest))

                manifest = java.manifest { attributes('Replaced': 'yes') }
                println("same after: " + parameters.manifest.is(manifest))
                parameters.configure {
                    manifest { attributes('After-Replace': 'yes') }
                }
            }
        """

        when:
        succeeds("jar")

        then:
        outputContains("same before: true")
        outputContains("same after: true")
        def manifest = new JarTestFixture(file("build/libs/root.jar")).manifest
        manifest.mainAttributes.getValue("Replaced") == "yes"
        manifest.mainAttributes.getValue("After-Replace") == "yes"
        manifest.mainAttributes.getValue("From-Task") == null
        manifest.mainAttributes.getValue("From-Parameters") == null
    }

    def "the manifest block in parameters fails when the task has no manifest"() {
        buildFile """
            plugins { id 'java' }

            tasks.named('jar', Jar) {
                manifest = null
                println("parameters manifest: " + parameters.manifest)
                parameters.configure {
                    manifest { attributes('X': 'y') }
                }
            }
        """

        when:
        fails("jar", "--dry-run")

        then:
        outputContains("parameters manifest: null")
        failure.assertHasCause("The manifest of the task was set to null. Set a manifest on the task first.")
    }

    def "the manifest in parameters in the Kotlin DSL"() {
        file("src/main/java/Main.java") << "public class Main {}"
        buildKotlinFile """
            plugins { java }

            tasks.jar {
                parameters.configure {
                    manifest {
                        attributes("From-Parameters" to "yes")
                    }
                    // The getter is nullable, so a direct use needs !!
                    manifest!!.attributes("Direct" to "yes")
                }
            }
        """

        when:
        succeeds("jar")

        then:
        def manifest = new JarTestFixture(file("build/libs/root.jar")).manifest
        manifest.mainAttributes.getValue("From-Parameters") == "yes"
        manifest.mainAttributes.getValue("Direct") == "yes"
    }

    def "configuration cache stores and reuses values set through parameters"() {
        def configurationCache = new ConfigurationCacheFixture(this)
        file("src/main/java/Main.java") << "public class Main {}"
        file("licenses/LICENSE.txt") << "license"
        file("web/index.html") << "index"
        buildFile """
            plugins { id 'war' }

            tasks.named('war', War) {
                parameters.configure {
                    entryCompression = providers.provider { ZipEntryCompression.STORED }
                    archiveClassifier = providers.provider { 'cc' }
                    preserveFileTimestamps = false
                    reproducibleFileTimestamp = 1000000000000L
                    manifest { attributes('Built-By-Parameters': providers.provider { 'yes' }) }
                    metaInf { from('licenses') }
                    webInf { from('web') }
                    classpath.from(files('web/index.html'))
                }
                doFirst {
                    println("values: " + [entryCompression, archiveClassifier.get(), preserveFileTimestamps, reproducibleFileTimestamp.get(), classpath.files*.name.contains('index.html')].join(' '))
                    println("same: " + manifest.is(parameters.manifest) + " " + archiveFile.is(parameters.archiveFile))
                }
            }
        """

        when:
        succeeds("war", "--configuration-cache")

        then:
        configurationCache.assertStateStored()
        outputContains("values: STORED cc false 1000000000000 true")
        outputContains("same: true true")
        assertWar()

        when:
        file("build/libs/root-cc.war").delete()
        succeeds("war", "--configuration-cache")

        then:
        configurationCache.assertStateLoaded()
        outputContains("values: STORED cc false 1000000000000 true")
        outputContains("same: true true")
        assertWar()
    }

    private void assertWar() {
        def archive = file("build/libs/root-cc.war")
        def fixture = new JarTestFixture(archive)
        fixture.hasDescendants("META-INF/LICENSE.txt", "WEB-INF/index.html", "WEB-INF/lib/index.html", "WEB-INF/classes/Main.class")
        assert fixture.manifest.mainAttributes.getValue("Built-By-Parameters") == "yes"
        new ZipFile(archive).withCloseable { zip ->
            assert zip.entries().toList().every { ZipEntry entry -> entry.method == ZipEntry.STORED }
        }
    }

    def "a name that parameters lacks binds to the task inside the block in the Groovy DSL"() {
        file("src/a.txt") << "a"
        file("src/b.tmp") << "b"
        buildFile """
            plugins { id 'base' }

            tasks.register('myWar', War) {
                destinationDirectory = layout.buildDirectory.dir('out')
                archiveFileName = 'my.war'
                parameters.configure {
                    from('src')
                    into('content')
                    exclude('**/*.tmp')
                    duplicatesStrategy = DuplicatesStrategy.FAIL
                    filePermissions { unix('rw-------') }
                    webXml = file('web.xml')
                }
                println("webXml: " + parameters.webXmlFile.get().asFile.name)
                println("duplicatesStrategy: " + duplicatesStrategy)
                println("filePermissions: " + parameters.filePermissions.get().toUnixNumeric())
            }
        """
        file("web.xml") << "<web-app/>"

        when:
        succeeds("myWar")

        then:
        outputContains("webXml: web.xml")
        outputContains("duplicatesStrategy: FAIL")
        outputContains("filePermissions: 384")
        // into() of the task moves the whole archive content, as on the eager side
        new ZipTestFixture(file("build/out/my.war")).hasDescendants("content/META-INF/MANIFEST.MF", "content/a.txt", "content/WEB-INF/web.xml")
    }

    def "a name that parameters lacks binds to the task inside the block in the Kotlin DSL"() {
        file("src/a.txt") << "a"
        file("src/b.tmp") << "b"
        file("web.xml") << "<web-app/>"
        buildKotlinFile """
            plugins { base }

            tasks.register<War>("myWar") {
                destinationDirectory = layout.buildDirectory.dir("out")
                archiveFileName = "my.war"
                parameters.configure {
                    from("src")
                    into("content")
                    exclude("**/*.tmp")
                    duplicatesStrategy = DuplicatesStrategy.FAIL
                    filePermissions { unix("rw-------") }
                    webXml = file("web.xml")
                }
                println("webXml: " + parameters.webXmlFile.get().asFile.name)
                println("duplicatesStrategy: " + duplicatesStrategy)
                println("filePermissions: " + parameters.filePermissions.get().toUnixNumeric())
            }
        """

        when:
        succeeds("myWar")

        then:
        outputContains("webXml: web.xml")
        outputContains("duplicatesStrategy: FAIL")
        outputContains("filePermissions: 384")
        // into() of the task moves the whole archive content, as on the eager side
        new ZipTestFixture(file("build/out/my.war")).hasDescendants("content/META-INF/MANIFEST.MF", "content/a.txt", "content/WEB-INF/web.xml")
    }

    def "block methods of the archive tasks and their parameters members"() {
        buildFile """
            plugins { id 'base' }

            // Methods of Task and its internal supertypes, such as doFirst and onlyIf, are left out
            [Zip, org.gradle.jvm.tasks.Jar, War].each { taskType ->
                def parametersType = taskType.getMethod('getParameters').returnType
                def blocks = new TreeSet()
                taskType.methods.findAll { m ->
                    m.parameterTypes.length > 0 && m.parameterTypes.last() in [Action, Closure] && !m.synthetic && !m.declaringClass.isAssignableFrom(org.gradle.api.internal.ConventionTask)
                }.each { m ->
                    def block = parametersType.methods.any { it.name == m.name }
                    def getter = parametersType.methods.any { it.name == 'get' + m.name.capitalize() }
                    blocks << (m.name + (block ? ' block' : getter ? ' getter-only' : ' none'))
                }
                println("BLOCKS " + taskType.simpleName + ": " + blocks.join(', '))
            }
        """

        when:
        succeeds("help")

        then:
        // Copy spec and task callbacks have no member: they bind to the task inside parameters.configure { }
        outputContains("BLOCKS Zip: dirPermissions getter-only, eachFile none, exclude none, expand none, filePermissions getter-only, filesMatching none, filesNotMatching none, filter none, from none, include none, into none, rename none")
        outputContains("BLOCKS Jar: dirPermissions getter-only, eachFile none, exclude none, expand none, filePermissions getter-only, filesMatching none, filesNotMatching none, filter none, from none, include none, into none, manifest block, metaInf block, rename none")
        outputContains("BLOCKS War: dirPermissions getter-only, eachFile none, exclude none, expand none, filePermissions getter-only, filesMatching none, filesNotMatching none, filter none, from none, include none, into none, manifest block, metaInf block, rename none, webInf block")
    }

    def "Tar and Ear are not converted and inherit parameters of their supertype"() {
        buildFile """
            plugins {
                id 'ear'
            }

            tasks.register('myTar', Tar) {
                parameters.configure {
                    preserveFileTimestamps = true
                    compression = Compression.GZIP
                }
                println("tar parameters: " + (parameters instanceof AbstractArchiveTaskParameters) + " " + (parameters instanceof ZipParameters))
                println("tar values: " + preserveFileTimestamps + " " + compression + " " + archiveExtension.get())
            }

            tasks.named('ear', org.gradle.plugins.ear.Ear) {
                parameters.configure {
                    metadataCharset = 'ISO-8859-1'
                    libDirName = 'libs'
                    metaInf { from('licenses') }
                }
                println("ear parameters: " + (parameters instanceof org.gradle.jvm.tasks.JarParameters) + " " + (parameters instanceof WarParameters))
                println("ear values: " + metadataCharset + " " + libDirName)
            }
        """

        when:
        succeeds("myTar", "ear", "--dry-run")

        then:
        outputContains("tar parameters: true false")
        outputContains("tar values: true GZIP tgz")
        outputContains("ear parameters: true false")
        outputContains("ear values: ISO-8859-1 libs")
    }

    def "the input and output names of jar and war do not change"() {
        file("src/main/java/Main.java") << "public class Main {}"
        buildFile """
            plugins { id 'war' }

            // Walks at configuration time, so that the test also runs with the configuration cache
            gradle.projectsEvaluated {
                ['jar', 'war'].each { taskName ->
                    def task = tasks.getByName(taskName)
                    def walker = gradle.services.get(org.gradle.internal.properties.bean.PropertyWalker)
                    def names = new TreeSet()
                    def visitor = java.lang.reflect.Proxy.newProxyInstance(getClass().classLoader, [org.gradle.internal.properties.PropertyVisitor] as Class[]) { proxy, method, args ->
                        if (method.name.startsWith('visit') && args && args[0] instanceof String) {
                            names << (method.name + ' ' + args[0])
                        }
                        null
                    }
                    walker.visitProperties(task, org.gradle.internal.reflect.validation.TypeValidationContext.NOOP, visitor)
                    names.each { println("PROP " + taskName + " " + it) }
                    task.inputs.properties.keySet().findAll { !it.startsWith('rootSpec') }.sort().each { println("INPUT " + taskName + " " + it) }
                }
            }
        """

        when:
        succeeds("help")

        then:
        def names = output.readLines().findAll { it.startsWith("PROP ") || it.startsWith("INPUT ") }
        // The names that Gradle 9.9.3 reports for the same build
        def common = [
            "visitInputProperty entryCompression",
            "visitInputProperty manifestContentCharset",
            "visitInputProperty metadataCharset",
            "visitInputProperty preserveFileTimestamps",
            "visitInputProperty reproducibleFileOrder",
            "visitInputProperty reproducibleFileTimestamp",
            "visitInputProperty zip64",
            "visitOutputFileProperty archiveFile",
        ]
        def inputs = ["entryCompression", "manifestContentCharset", "metadataCharset", "preserveFileTimestamps", "reproducibleFileOrder", "reproducibleFileTimestamp", "zip64"]
        names == common.collect { "PROP jar " + it } +
            inputs.collect { "INPUT jar " + it } +
            (["visitInputFileProperty classpath", "visitInputFileProperty webXmlFile"] + common).collect { "PROP war " + it } +
            inputs.collect { "INPUT war " + it }
    }
}
