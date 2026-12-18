plugins {
    id("gradlebuild.internal.java")
}

description = "Collection of test fixtures for integration tests, internal use only"

sourceSets {
    main {
        // Incremental Groovy joint-compilation doesn't work with the Error Prone annotation processor
        errorprone.enabled = false
    }
}

dependencies {
    api(projects.baseServices) {
        because("Part of the public API, used by spock AST transformer")
    }
    api(projects.buildCacheBase)
    api(projects.buildOperations)
    api(projects.buildOperationsTrace)
    api(projects.concurrent)
    api(projects.coreApi)
    api(projects.hashing)
    api(projects.internalTesting) {
        because("Part of the public API")
    }
    api(projects.stdlibJavaExtensions)
    api(projects.jvmServices) {
        because("Exposing jvm metadata via AvailableJavaHomes")
    }
    api(projects.internalDistributionTesting)
    api(projects.logging)
    api(projects.loggingApi)
    api(projects.native)
    api(projects.problemsApi)
    api(projects.processServicesApi)
    api(projects.processServicesBase)
    api(projects.serviceLookup)

    api(libs.groovy)
    api(testLibs.hamcrest)
    api(libs.jansi)
    api(libs.jgit) {
        because("Some tests require a git reportitory - see AbstractIntegrationSpec.initGitDir(")
    }
    api(libs.jsr305)
    api(testLibs.junit) {
        because("Part of the public API, used by spock AST transformer")
    }
    api(providedLibs.mavenResolverApi) {
        because("For ApiMavenResolver. API we interact with to resolve Maven graphs & artifacts")
    }
    api(testLibs.samplesCheck) {
        exclude(module = "groovy-all")
    }
    api(testLibs.samplesDiscovery)
    api(libs.slf4jApi)
    api(libs.sshdCommon)
    api(libs.sshdCore)
    api(libs.sshdSftp)
    api(testLibs.spock) {
        because("Part of the public API")
    }

    implementation(projects.baseServicesGroovy)
    implementation(projects.buildCache)
    implementation(projects.buildCacheCore)
    implementation(projects.buildDiscovery)
    implementation(projects.buildDiscoveryImpl)
    implementation(projects.buildOption)
    implementation(projects.buildProcessServices)
    implementation(projects.buildState)
    implementation(projects.classloaders)
    implementation(projects.cli)
    implementation(projects.clientServices)
    implementation(projects.core)
    implementation(projects.coreFlowServicesApi)
    implementation(projects.daemonMessaging)
    implementation(projects.daemonProtocol)
    implementation(projects.daemonServices)
    implementation(projects.dependencyManagement)
    implementation(projects.enterpriseOperations)
    implementation(projects.fileCollections)
    implementation(projects.fileTemp)
    implementation(projects.gradleCli)
    implementation(projects.instrumentationAgentServices)
    implementation(projects.io)
    implementation(projects.launcher)
    implementation(projects.messaging)
    implementation(projects.modelCore)
    implementation(projects.modelReflect)
    implementation(projects.persistentCache)
    implementation(projects.processServices)
    implementation(projects.scopedPersistentCache)
    implementation(projects.serialization)
    implementation(projects.serviceProvider)
    implementation(projects.serviceRegistryBuilder)
    implementation(projects.startParameter)
    implementation(projects.time)

    implementation(testFixtures(projects.buildProcessServices))
    implementation(testFixtures(projects.core))

    implementation(libs.commonsIo)
    implementation(libs.commonsLang)
    implementation(libs.configurationCacheReportFixtures) {
        because("The configuration cache report fixture reads the report data the library writes")
    }
    testImplementation(libs.configurationCacheReport) {
        because("The configuration cache report fixture is tested against reports the library writes")
    }
    implementation(libs.groovyJson)
    implementation(libs.guava)
    implementation(libs.inject)
    implementation(testLibs.junit5JupiterApi)
    implementation(testLibs.littleproxy)
    implementation(testLibs.mavenResolverSupplier) {
        because("For ApiMavenResolver. Wires together implementation for maven-resolver-api")
    }
    implementation(testLibs.mavenResolverProvider) {
        because("For ApiMavenResolver. Provides MavenRepositorySystemUtils")
    }
    implementation(testLibs.nettyCodecHttp)
    implementation(testLibs.nettyTransport)
    implementation(testLibs.opentest4j)
    implementation(testLibs.socksProxy)
    implementation(libs.sshdScp)

    compileOnly(libs.jspecify)
    compileOnly(libs.kotlinStdlib) {
        because("""Fixes:
            compiler message file broken: key=compiler.misc.msg.bug arguments=11.0.21, {1}, {2}, {3}, {4}, {5}, {6}, {7}
            java.lang.AssertionError: typeSig ERROR""")
    }

    runtimeOnly(testLibs.mavenResolverImpl) {
        because("For ApiMavenResolver. Implements maven-resolver-api")
    }
    runtimeOnly(testLibs.mavenResolverConnectorBasic) {
        because("For ApiMavenResolver. To use resolver transporters")
    }
    runtimeOnly(testLibs.mavenResolverTransportFile) {
        because("For ApiMavenResolver. To resolve file:// URLs")
    }
    runtimeOnly(testLibs.mavenResolverTransportHttp) {
        because("For ApiMavenResolver. To resolve http:// URLs")
    }
    runtimeOnly(testLibs.nettyCodecHaproxy) {
        because("LittleProxy loads HAProxy classes at runtime but does not declare the dependency")
    }
    runtimeOnly(testLibs.nettyCommon)
    runtimeOnly(testLibs.nettyHandler)

    testRuntimeOnly(projects.distributionsCore) {
        because("Tests instantiate DefaultClassLoaderRegistry which requires a 'gradle-plugins.properties' through DefaultPluginModuleRegistry")
    }

    integTestDistributionRuntimeOnly(projects.distributionsCore)
}

dependencyAnalysis {
    issues {
        onDuplicateClassWarnings {
            // kotlin-build-tools-impl bundles these jsr305 annotations
            exclude("javax/annotation/Nonnull", "javax/annotation/Nullable")
        }
    }
}
