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
import org.gradle.testing.testengine.util.DirectoryScanner;
import org.junit.platform.engine.DiscoverySelector;
import org.junit.platform.engine.EngineDiscoveryRequest;
import org.junit.platform.engine.EngineExecutionListener;
import org.junit.platform.engine.ExecutionRequest;
import org.junit.platform.engine.TestDescriptor;
import org.junit.platform.engine.TestEngine;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.engine.UniqueId;
import org.junit.platform.engine.discovery.DirectorySelector;
import org.junit.platform.engine.discovery.DiscoverySelectors;
import org.junit.platform.engine.discovery.FileSelector;
import org.junit.platform.engine.support.descriptor.AbstractTestDescriptor;
import org.junit.platform.engine.support.descriptor.EngineDescriptor;
import org.junit.platform.engine.support.descriptor.FileSource;
import org.junit.platform.engine.support.discovery.EngineDiscoveryRequestResolver;
import org.junit.platform.engine.support.discovery.SelectorResolver;

import java.io.File;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Discovers each test definition file as a container that may register tests while running.
 * <p>
 * Each test defined in a file runs as a {@code CONTAINER_AND_TEST} node without children and prints a line when it executes.
 * A file that defines no tests runs as a container without any children.
 */
public class EmptyDynamicResourceBasedTestEngine implements TestEngine {
    public static final String ENGINE_ID = "empty-dynamic-rbt-engine";
    public static final String ENGINE_NAME = "Resource Based Test Engine (Empty Dynamic)";

    @Override
    public String getId() {
        return ENGINE_ID;
    }

    @Override
    public TestDescriptor discover(EngineDiscoveryRequest discoveryRequest, UniqueId uniqueId) {
        EngineDescriptor engineDescriptor = new EngineDescriptor(uniqueId, ENGINE_NAME);

        EngineDiscoveryRequestResolver.builder()
            .addSelectorResolver(new FileContainerSelectorResolver())
            .build()
            .resolve(discoveryRequest, engineDescriptor);

        return engineDescriptor;
    }

    @Override
    public void execute(ExecutionRequest executionRequest) {
        EngineExecutionListener listener = executionRequest.getEngineExecutionListener();
        executionRequest.getRootTestDescriptor().getChildren().forEach(container -> {
            listener.executionStarted(container);
            container.getChildren().forEach(test -> {
                listener.executionStarted(test);
                System.out.println("Executed " + test.getDisplayName());
                listener.executionFinished(test, TestExecutionResult.successful());
            });
            listener.executionFinished(container, TestExecutionResult.successful());
        });
    }

    private static final class FileContainerSelectorResolver implements SelectorResolver {
        private final DirectoryScanner directoryScanner = new DirectoryScanner();

        @Override
        public Resolution resolve(DirectorySelector selector, Context context) {
            List<File> contents = directoryScanner.scanDirectory(selector.getDirectory(), true);
            if (contents.isEmpty()) {
                return Resolution.unresolved();
            }

            Set<DiscoverySelector> selectors = new LinkedHashSet<>();
            for (File file : contents) {
                if (file.isFile()) {
                    selectors.add(DiscoverySelectors.selectFile(file.getAbsolutePath()));
                } else if (file.isDirectory()) {
                    selectors.add(DiscoverySelectors.selectDirectory(file.getAbsolutePath()));
                }
            }
            return Resolution.selectors(selectors);
        }

        @Override
        public Resolution resolve(FileSelector selector, Context context) {
            File file = selector.getFile();
            if (!directoryScanner.getTestFileParser().isValidTestDefinitionFile(file)) {
                return Resolution.unresolved();
            }

            Optional<FileContainerDescriptor> container = context.addToParent(parent -> Optional.of(new FileContainerDescriptor(parent.getUniqueId(), file)));
            container.ifPresent(it -> directoryScanner.getTestFileParser().parseTestNames(file)
                .forEach(testName -> it.addChild(new ResourceBasedTestDescriptor(it.getUniqueId(), file, testName, true))));
            return container.map(it -> Resolution.match(Match.exact(it))).orElse(Resolution.unresolved());
        }
    }

    private static final class FileContainerDescriptor extends AbstractTestDescriptor {
        private FileContainerDescriptor(UniqueId parentId, File file) {
            super(parentId.append("testDefinitionContainer", file.getName()), file.getName(), FileSource.from(file));
        }

        @Override
        public Type getType() {
            return Type.CONTAINER;
        }

        @Override
        public boolean mayRegisterTests() {
            return true;
        }
    }
}
