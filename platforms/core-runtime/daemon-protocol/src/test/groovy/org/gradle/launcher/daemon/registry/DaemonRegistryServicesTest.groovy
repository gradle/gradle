/*
 * Copyright 2011 the original author or authors.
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
package org.gradle.launcher.daemon.registry

import org.gradle.cache.FileLockManager
import org.gradle.cache.internal.DefaultFileLockManager
import org.gradle.cache.internal.ProcessMetaDataProvider
import org.gradle.cache.internal.locklistener.FileLockContentionHandler
import org.gradle.internal.file.Chmod
import org.gradle.internal.jvm.Jvm
import org.gradle.internal.remote.internal.inet.SocketInetAddress
import org.gradle.internal.service.ServiceRegistry
import org.gradle.internal.service.ServiceRegistryBuilder
import org.gradle.jvm.toolchain.JavaLanguageVersion
import org.gradle.launcher.daemon.context.DefaultDaemonContext
import org.gradle.launcher.daemon.startup.DaemonPriority
import org.gradle.test.fixtures.ConcurrentTestUtil
import org.gradle.test.fixtures.file.TestNameTestDirectoryProvider
import org.gradle.test.fixtures.lifecycle.Fixture
import org.junit.Rule
import spock.lang.Specification

import static org.gradle.internal.nativeintegration.services.NativeServices.NativeServicesMode
import static org.gradle.launcher.daemon.server.api.DaemonState.Idle

class DaemonRegistryServicesTest extends Specification {
    @Fixture
    TestNameTestDirectoryProvider tmp = new TestNameTestDirectoryProvider(getClass())
    @Rule
    ConcurrentTestUtil concurrent = new ConcurrentTestUtil()

    def parentRegistry = ServiceRegistryBuilder.builder()
        .provider {
            it.add(FileLockManager, new DefaultFileLockManager(Stub(ProcessMetaDataProvider), Stub(FileLockContentionHandler)))
            it.add(Chmod, Stub(Chmod))
        }.build()

    ServiceRegistry registry(baseDir) {
        ServiceRegistryBuilder.builder()
            .parent(parentRegistry)
            .provider(new DaemonRegistryServices(tmp.createDir(baseDir)))
            .build()
    }

    def "same daemon registry instance is used for same daemon registry file across service instances"() {
        expect:
        registry("a").get(DaemonRegistry).is(registry("a").get(DaemonRegistry))
        !registry("a").get(DaemonRegistry).is(registry("b").get(DaemonRegistry))
    }

    def "the registry can be concurrently written to"() {
        when:
        // obtain localhost address ahead of time as the first call in a JVM can take multiple secs in some systems
        def localhost = Inet6Address.getLocalHost()
        def registry = registry("someDir").get(DaemonRegistry)
        5.times { idx ->
            concurrent.start {
                def context = new DefaultDaemonContext(
                    "$idx",
                    new File("$idx"),
                    JavaLanguageVersion.current(),
                    Jvm.current().getVendor(),
                    new File("$idx"),
                    idx,
                    5000,
                    [],
                    false,
                    NativeServicesMode.ENABLED,
                    DaemonPriority.NORMAL
                )
                registry.store(new DaemonInfo(
                    new SocketInetAddress(localhost, (int) (8888 + idx)), context, "foo-$idx".bytes, Idle))
            }
        }
        concurrent.finished()

        then:
        registry.all.size() == 5
    }
}
