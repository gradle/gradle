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

package org.gradle.testing.testengine.engine;

import org.gradle.testing.testengine.descriptor.ResourceBasedTestDescriptor;
import org.junit.platform.engine.EngineDiscoveryRequest;
import org.junit.platform.engine.EngineExecutionListener;
import org.junit.platform.engine.ExecutionRequest;
import org.junit.platform.engine.TestDescriptor;
import org.junit.platform.engine.TestEngine;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.engine.UniqueId;
import org.junit.platform.engine.support.descriptor.EngineDescriptor;
import org.junit.platform.engine.support.discovery.EngineDiscoveryRequestResolver;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;

/**
 * A resource-based test engine whose tests fail depending on how often they ran.
 *
 * <p>The engine records each run of a test in the file {@code attempts-<test name>.txt} in the working directory.
 * A test whose name starts with {@code failsOnce} fails the first time that it runs.
 * A test whose name starts with {@code alwaysFails} fails each time.
 * All other tests pass.</p>
 */
public class FlakyResourceBasedTestEngine implements TestEngine {
    public static final String ENGINE_ID = "flaky-rbt-engine";
    public static final String ENGINE_NAME = "Flaky Resource Based Test Engine";

    @Override
    public String getId() {
        return ENGINE_ID;
    }

    @Override
    public TestDescriptor discover(EngineDiscoveryRequest discoveryRequest, UniqueId uniqueId) {
        EngineDescriptor engineDescriptor = new EngineDescriptor(uniqueId, ENGINE_NAME);

        EngineDiscoveryRequestResolver.builder()
            .addSelectorResolver(new ResourceBasedSelectorResolver())
            .build()
            .resolve(discoveryRequest, engineDescriptor);

        return engineDescriptor;
    }

    @Override
    public void execute(ExecutionRequest executionRequest) {
        EngineExecutionListener listener = executionRequest.getEngineExecutionListener();
        executionRequest.getRootTestDescriptor().getChildren().forEach(test -> {
            if (test instanceof ResourceBasedTestDescriptor) {
                listener.executionStarted(test);
                listener.executionFinished(test, run(((ResourceBasedTestDescriptor) test).getName()));
            } else {
                throw new IllegalStateException("Cannot execute test: " + test + " of type: " + test.getClass().getName());
            }
        });
    }

    private static TestExecutionResult run(String name) {
        long attempt = recordAttempt(name);
        if (name.startsWith("alwaysFails") || (name.startsWith("failsOnce") && attempt == 1)) {
            return TestExecutionResult.failed(new RuntimeException("fail me!"));
        }
        return TestExecutionResult.successful();
    }

    private static long recordAttempt(String name) {
        Path attempts = Paths.get("attempts-" + name + ".txt");
        try {
            Files.write(attempts, "x".getBytes(), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            return Files.size(attempts);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
