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

package org.gradle.launcher.daemon.client

import org.gradle.internal.remote.internal.Connection
import org.gradle.launcher.daemon.protocol.Stop
import spock.lang.Specification

public class StopDispatcherTest extends Specification {

    def dispatcher = new StopDispatcher()
    def connection = Mock(Connection)

    def "returns failed dispatch and does not receive"() {
        given:
        def message = new Stop(UUID.randomUUID())
        def dispatchFailure = new RuntimeException("Cannot dispatch")
        connection.dispatch(message) >> { throw dispatchFailure }

        when:
        def failure = dispatcher.dispatch(connection, message)

        then:
        0 * connection.receive()
        failure == dispatchFailure
    }

    def "returns failed receive"() {
        given:
        def message = new Stop(UUID.randomUUID())
        def receiveFailure = new RuntimeException("Cannot receive")
        connection.receive() >> { throw receiveFailure }

        when:
        def failure = dispatcher.dispatch(connection, message)

        then:
        1 * connection.dispatch(_)
        failure == receiveFailure
    }
}
