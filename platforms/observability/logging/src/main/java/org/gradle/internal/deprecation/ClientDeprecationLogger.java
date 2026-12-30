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

package org.gradle.internal.deprecation;

import org.gradle.internal.service.scopes.Scope;
import org.gradle.internal.service.scopes.ServiceScope;

import javax.annotation.CheckReturnValue;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Reports deprecations from the Gradle client, where {@link DeprecationLogger} is not available.
 * <p>
 * There is one for each build request, provided as a service to the code that runs for that request. The command-line client runs a single
 * build request, so it provides one in its global services. The Tooling API provider serves many requests at once, so it creates one for each.
 * Deprecations are built as with {@link DeprecationLogger}, but {@link DeprecationMessageBuilder.WithDocumentation#nagUser()}
 * only records them. The client sends them with the build request, and the build emits them once deprecation logging is initialized,
 * so they honor the warning mode and appear in the deprecation summary and the Problems API like any other deprecation.
 * <p>
 * The client runs no user code, so all of these deprecations are about how Gradle was invoked.
 * <p>
 * Deprecations must be reported before the build starts. Once the client has handed the request to the build, see {@link #buildStarted()},
 * reporting a deprecation fails, as it could no longer reach the user.
 */
@ServiceScope(Scope.Global.class)
public class ClientDeprecationLogger {

    private final CopyOnWriteArrayList<ClientDeprecation> deprecations = new CopyOnWriteArrayList<>();
    private final DeprecationMessageBuilder.Sink sink = (builder, calledFrom) -> record(builder.build());
    private volatile boolean buildStarted;

    /**
     * Output: ${feature} has been deprecated.
     *
     * @see DeprecationLogger#deprecateBuildInvocationFeature(String)
     */
    @CheckReturnValue
    public DeprecationMessageBuilder<?> deprecateBuildInvocationFeature(String feature) {
        return recording(DeprecationLogger.deprecateBuildInvocationFeature(feature));
    }

    /**
     * Output: ${behaviour}. This behavior is deprecated.
     *
     * @see DeprecationLogger#deprecateBehaviour(String)
     */
    @CheckReturnValue
    public DeprecationMessageBuilder.DeprecateBehaviour deprecateBehaviour(String behaviour) {
        return recording(DeprecationLogger.deprecateBehaviour(behaviour));
    }

    /**
     * Output: ${action} has been deprecated.
     *
     * @see DeprecationLogger#deprecateAction(String)
     */
    @CheckReturnValue
    public DeprecationMessageBuilder.DeprecateAction deprecateAction(String action) {
        return recording(DeprecationLogger.deprecateAction(action));
    }

    /**
     * Output: The ${systemProperty} system property has been deprecated.
     *
     * @see DeprecationLogger#deprecateSystemProperty(String)
     */
    @CheckReturnValue
    public DeprecationMessageBuilder.DeprecateSystemProperty deprecateSystemProperty(String systemProperty) {
        return recording(DeprecationLogger.deprecateSystemProperty(systemProperty));
    }

    /**
     * The deprecations reported so far, in the order they were first reported.
     * <p>
     * This is a live view: the client sends the build request after it has connected to a daemon, so it includes deprecations reported while starting the daemon.
     */
    public List<ClientDeprecation> getDeprecations() {
        return Collections.unmodifiableList(deprecations);
    }

    /**
     * Called by the client when the build has started, with the deprecations reported so far. Reporting a deprecation after this fails.
     * <p>
     * The client calls this once the build process has accepted the request, not when it sends it: until then the client can still retry
     * with another daemon, or start one, and report more deprecations that go with the next attempt.
     */
    public void buildStarted() {
        buildStarted = true;
    }

    private <T extends DeprecationMessageBuilder<?>> T recording(T builder) {
        builder.setSink(sink);
        return builder;
    }

    private void record(DeprecationMessage message) {
        ClientDeprecation deprecation = ClientDeprecation.of(message);
        if (buildStarted) {
            throw new IllegalStateException("A client deprecation was reported after the build started, so it cannot reach the user. "
                + "Report client deprecations before the client hands the build request to the build process. Deprecation: " + deprecation);
        }
        // A deprecation can be reported more than once for a request, for example when the client starts more than one daemon
        deprecations.addIfAbsent(deprecation);
    }
}
