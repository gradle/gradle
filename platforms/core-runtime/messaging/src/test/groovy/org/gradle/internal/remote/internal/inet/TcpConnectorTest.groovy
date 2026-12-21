/*
 * Copyright 2010 the original author or authors.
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
package org.gradle.internal.remote.internal.inet

import org.gradle.api.Action
import org.gradle.internal.id.UUIDGenerator
import org.gradle.internal.remote.internal.ConnectCompletion
import org.gradle.internal.remote.internal.ConnectException
import org.gradle.internal.remote.internal.MessageIOException
import org.gradle.internal.serialize.BaseSerializerFactory
import org.gradle.internal.serialize.Decoder
import org.gradle.internal.serialize.Encoder
import org.gradle.internal.serialize.Serializer
import org.gradle.internal.serialize.Serializers
import org.gradle.test.fixtures.concurrent.ConcurrentSpec
import org.gradle.test.fixtures.lifecycle.Fixture
import org.gradle.test.precondition.Requires
import org.gradle.test.preconditions.OsTestPreconditions

import org.gradle.util.ports.ReleasingPortAllocator
import spock.lang.Issue
import spock.lang.Shared
import spock.lang.Timeout

import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel

@Timeout(60)
class TcpConnectorTest extends ConcurrentSpec {
    @Shared def serializer = Serializers.stateful(BaseSerializerFactory.STRING_SERIALIZER)
    final def idGenerator = new UUIDGenerator()
    final def addressFactory = new InetAddressFactory()
    final def outgoingConnector = new TcpOutgoingConnector()
    final def incomingConnector = new TcpIncomingConnector(executorFactory, addressFactory, idGenerator, 1)
    final byte[] connectionToken = "0123456789abcdef0123456789abcdef".bytes
    @Fixture
    public ReleasingPortAllocator portAllocator = new ReleasingPortAllocator()

    def "client can connect to server"() {
        Action action = Mock()

        when:
        def acceptor = incomingConnector.accept(action, false, connectionToken)
        def connection = outgoingConnector.connect(acceptor.address, connectionToken).create(serializer)

        then:
        connection != null

        cleanup:
        acceptor?.stop()
        connection?.stop()
    }

    def "client can connect to server using remote addresses"() {
        Action action = Mock()

        when:
        def acceptor = incomingConnector.accept(action, true, connectionToken)
        def connection = outgoingConnector.connect(acceptor.address, connectionToken).create(serializer)

        then:
        connection != null

        cleanup:
        acceptor?.stop()
        connection?.stop()
    }

    def "server executes action when incoming connection received"() {
        Action action = Mock()

        when:
        def acceptor = incomingConnector.accept(action, false, connectionToken)
        def connection = outgoingConnector.connect(acceptor.address, connectionToken).create(serializer)
        thread.blockUntil.connected

        then:
        1 * action.execute(!null) >> { instant.connected }

        cleanup:
        acceptor?.stop()
        connection?.stop()
    }

    def "client throws exception when cannot connect to server"() {
        def address = new MultiChoiceAddress(idGenerator.generateId(), portAllocator.assignPort(), [InetAddress.getByName("localhost")])

        when:
        outgoingConnector.connect(address, connectionToken)

        then:
        ConnectException e = thrown()
        e.message.startsWith "Could not connect to server ${address}."
        e.cause instanceof java.net.ConnectException
    }

    def "the exception includes last failure when cannot connect"() {
        def address = new MultiChoiceAddress(idGenerator.generateId(), portAllocator.assignPort(), [InetAddress.getByName("localhost"), InetAddress.getByName("127.0.0.1")])

        when:
        outgoingConnector.connect(address, connectionToken)

        then:
        ConnectException e = thrown()
        e.message.startsWith "Could not connect to server ${address}."
        e.cause instanceof java.net.ConnectException
    }

    def "client does not connect to an address of another machine"() {
        // TEST-NET-1, reserved for documentation and never assigned to a local interface
        def remote = InetAddress.getByName("192.0.2.1")
        def address = new MultiChoiceAddress(idGenerator.generateId(), portAllocator.assignPort(), [remote])

        when:
        outgoingConnector.connect(address, connectionToken)

        then:
        ConnectException e = thrown()
        e.message.startsWith "Could not connect to server ${address}."
        e.cause.message == "${remote} is not an address of this machine."
    }

    def "client cannot connect after server stopped"() {
        when:
        def acceptor = incomingConnector.accept(Mock(Action), false, connectionToken)
        acceptor.stop()
        outgoingConnector.connect(acceptor.address, connectionToken)

        then:
        ConnectException e = thrown()
        e.message.startsWith "Could not connect to server ${acceptor.address}."
        e.cause instanceof java.net.ConnectException
    }

    def "server closes connection when action fails"() {
        Action action = Mock()

        given:
        _ * action.execute(_) >> {
            throw new RuntimeException()
        }

        when:
        def acceptor = incomingConnector.accept(action, false, connectionToken)
        def connection = outgoingConnector.connect(acceptor.address, connectionToken).create(serializer)
        def result = connection.receive()

        then:
        result == null

        cleanup:
        connection.stop()
        acceptor?.stop()
    }

    def "server stops accepting connections when action fails"() {
        Action action = Mock()

        given:
        _ * action.execute(_) >> {
            throw new RuntimeException()
        }

        when:
        def acceptor = incomingConnector.accept(action, false, connectionToken)
        async {
            def connection = outgoingConnector.connect(acceptor.address, connectionToken).create(serializer)
            connection.stop()
        }
        outgoingConnector.connect(acceptor.address, connectionToken)

        then:
        ConnectException e = thrown()
        e.message.startsWith "Could not connect to server ${acceptor.address}."
        e.cause instanceof java.net.ConnectException

        cleanup:
        acceptor?.stop()
    }

    def "acceptor stop blocks until accept action has completed"() {
        Action action = Mock()

        given:
        1 * action.execute(_) >> {
            instant.connected
            thread.block()
            instant.actionFinished
        }

        when:
        def acceptor = incomingConnector.accept(action, false, connectionToken)
        def connection = outgoingConnector.connect(acceptor.address, connectionToken).create(serializer)
        thread.blockUntil.connected
        operation.stop {
            acceptor.stop()
        }

        then:
        operation.stop.end > instant.actionFinished

        cleanup:
        acceptor?.stop()
        connection?.stop()
    }

    def "can receive message from peer after peer has closed connection"() {
        // This is a test to simulate the messaging that the daemon does on build completion, in order to validate some assumptions

        when:
        def acceptor = incomingConnector.accept({ ConnectCompletion event ->
            def conn = event.create(serializer)
            conn.dispatch("bye")
            conn.stop()
            instant.closed
        } as Action, false, connectionToken)

        def connection = outgoingConnector.connect(acceptor.address, connectionToken).create(serializer)
        thread.blockUntil.closed

        then:
        connection.receive() == "bye"
        connection.receive() == null

        cleanup:
        connection?.stop()
        acceptor?.stop()
    }

    def "returns null on failure to receive due to truncated input"() {
        given:
        def incomingSerializer = { Encoder encoder, String value ->
            encoder.writeInt(value.length())
        } as Serializer
        def action = { ConnectCompletion completion ->
            def conn = completion.create(Serializers.stateful(incomingSerializer))
            conn.dispatch("string")
            conn.stop()
        } as Action
        def outgoingSerializer = { Decoder decoder ->
            decoder.readInt()
            return decoder.readString()
        } as Serializer

        when:
        def acceptor = incomingConnector.accept(action, false, connectionToken)
        def connection = outgoingConnector.connect(acceptor.address, connectionToken).create(Serializers.stateful(outgoingSerializer))
        def result = connection.receive()

        then:
        result == null

        cleanup:
        connection?.stop()
        acceptor?.stop()
    }

    def "reports failure to receive due to broken serializer"() {
        def outgoingSerializer = Mock(Serializer)
        def failure = new RuntimeException()

        given:
        def action = { ConnectCompletion completion ->
            def conn = completion.create(serializer)
            conn.dispatch("string")
            conn.stop()
        } as Action
        outgoingSerializer.read(_) >> { Decoder decoder ->
            throw failure
        }

        when:
        def acceptor = incomingConnector.accept(action, false, connectionToken)
        def connection = outgoingConnector.connect(acceptor.address, connectionToken).create(Serializers.stateful(outgoingSerializer))
        connection.receive()

        then:
        MessageIOException e = thrown()
        e.message == "Could not read message from '${connection.remoteAddress}'."
        e.cause == failure

        cleanup:
        connection?.stop()
        acceptor?.stop()
    }

    @Issue("GRADLE-2316")
    @Requires(OsTestPreconditions.NotMacOs) // https://github.com/gradle/gradle-private/issues/2832
    def "detects self connect when outgoing connection binds to same port"() {
        given:
        def socketChannel = SocketChannel.open()
        def communicationAddress = addressFactory.getLocalBindingAddress()
        def bindAnyPort = new InetSocketAddress(communicationAddress, 0)
        socketChannel.socket().bind(bindAnyPort)
        def selfConnect = new InetSocketAddress(communicationAddress, socketChannel.socket().getLocalPort())

        when:
        socketChannel.socket().connect(selfConnect)

        then:
        outgoingConnector.detectSelfConnect(socketChannel)

        cleanup:
        socketChannel.close()
    }

    @Issue("GRADLE-2316")
    def "does not detect self connect when outgoing connection bind to different ports"() {
        given:
        def action = Mock(Action)
        def socketChannel = SocketChannel.open()
        def acceptor = incomingConnector.accept(action, false, connectionToken)
        def communicationAddress = addressFactory.getLocalBindingAddress()
        def bindAnyPort = new InetSocketAddress(communicationAddress, 0)
        def connectAddress = new InetSocketAddress(communicationAddress, acceptor.address.port)

        when:
        socketChannel.socket().bind(bindAnyPort)
        socketChannel.socket().connect(connectAddress)
        socketChannel.socket().outputStream.write(TcpOutgoingConnector.CONNECTION_PREAMBLE)
        socketChannel.socket().outputStream.flush()

        then:
        !outgoingConnector.detectSelfConnect(socketChannel)

        cleanup:
        acceptor?.stop()
        socketChannel?.close()
    }

    @Issue("https://github.com/gradle/gradle/issues/27801")
    def "refuses connections that don't provide a handshake"() {
        given:
        def connected = false
        def action = { connected = true  }
        def socketChannel = SocketChannel.open()
        def acceptor = incomingConnector.accept(action, false, connectionToken)
        def communicationAddress = addressFactory.getLocalBindingAddress()
        def bindAnyPort = new InetSocketAddress(communicationAddress, 0)
        def connectAddress = new InetSocketAddress(communicationAddress, acceptor.address.port)

        when:
        socketChannel.socket().bind(bindAnyPort)
        socketChannel.socket().connect(connectAddress)
        acceptor.stop()

        then:
        !connected

        cleanup:
        acceptor?.stop()
        socketChannel?.close()
    }

    def "server executes action when incoming connection presents the expected connection token"() {
        Action action = Mock()
        def token = "0123456789abcdef0123456789abcdef".bytes

        when:
        def acceptor = incomingConnector.accept(action, false, token)
        def connection = outgoingConnector.connect(acceptor.address, token).create(serializer)
        thread.blockUntil.connected

        then:
        1 * action.execute(!null) >> { instant.connected }

        cleanup:
        acceptor?.stop()
        connection?.stop()
    }

    def "client and server refuse each other when they hold different connection tokens"() {
        given:
        def connected = false
        def action = { connected = true }
        def acceptor = incomingConnector.accept(action, false, "0123456789abcdef0123456789abcdef".bytes)

        when:
        outgoingConnector.connect(acceptor.address, "fedcba9876543210fedcba9876543210".bytes)

        then:
        thrown(ConnectException)
        !connected

        cleanup:
        acceptor?.stop()
    }

    def "client sends only its proof to a server that cannot prove it holds the connection token"() {
        given:
        def squatter = ServerSocketChannel.open()
        squatter.bind(new InetSocketAddress(addressFactory.localBindingAddress, 0))
        def address = new MultiChoiceAddress(idGenerator.generateId(), squatter.socket().localPort, [addressFactory.localBindingAddress])
        def received = new ByteArrayOutputStream()
        def squatterThread = Thread.start {
            def socket = squatter.accept().socket()
            socket.outputStream.write(new byte[ConnectionHandshake.PROOF_LENGTH])
            socket.outputStream.flush()
            received << socket.inputStream
            socket.close()
        }

        when:
        outgoingConnector.connect(address, connectionToken)

        then:
        ConnectException e = thrown()
        e.cause.message == "Peer did not prove it holds the expected connection token"

        when:
        squatterThread.join()

        then:
        received.toByteArray() as List == (TcpOutgoingConnector.CONNECTION_PREAMBLE as List) + (ConnectionHandshake.clientProof(connectionToken) as List)

        cleanup:
        squatter?.close()
    }

    def "times out and refuses connections that send the preamble but no connection token"() {
        given:
        def connected = false
        def action = { connected = true }
        def socketChannel = SocketChannel.open()
        def acceptor = incomingConnector.accept(action, false, "0123456789abcdef0123456789abcdef".bytes)
        def communicationAddress = addressFactory.getLocalBindingAddress()
        def connectAddress = new InetSocketAddress(communicationAddress, acceptor.address.port)

        when:
        socketChannel.socket().bind(new InetSocketAddress(communicationAddress, 0))
        socketChannel.socket().connect(connectAddress)
        socketChannel.socket().outputStream.write(TcpOutgoingConnector.CONNECTION_PREAMBLE)
        socketChannel.socket().outputStream.flush()
        acceptor.stop()

        then:
        !connected

        cleanup:
        socketChannel?.close()
    }
}
