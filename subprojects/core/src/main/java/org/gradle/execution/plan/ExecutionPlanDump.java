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

package org.gradle.execution.plan;

import org.gradle.internal.UncheckedException;
import org.gradle.util.Path;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Writes a finalized plan to a text file, so that plans can be compared between builds.
 * <p>
 * The file names nodes by {@link Node#getStableLabel()}, and lists relationships sorted by label.
 * The same build gives the same file.
 */
@NullMarked
public class ExecutionPlanDump {
    private static final Object FILE_LOCK = new Object();

    private final File directory;
    private final Path buildPath;

    public ExecutionPlanDump(File directory, Path buildPath) {
        this.directory = directory;
        this.buildPath = buildPath;
    }

    void write(Set<Node> entryNodes, Map<Node, Integer> entryOrdinals, List<Node> scheduledNodes, Set<Node> filteredNodes) {
        StringBuilder builder = new StringBuilder();
        builder.append("build ").append(buildPath).append('\n');
        builder.append("entry nodes:\n");
        for (Node node : entryNodes) {
            Integer ordinal = entryOrdinals.get(node);
            builder.append("  ").append(ordinal == null ? groupOf(node) : "ordinal " + ordinal).append(": ").append(node.getStableLabel()).append('\n');
        }
        builder.append("scheduled nodes:\n");
        for (Node node : scheduledNodes) {
            builder.append("  ").append(kindOf(node)).append(' ').append(node.getStableLabel()).append('\n');
            builder.append("    group: ").append(groupOf(node.getGroup())).append('\n');
            appendLabels(builder, "dependencies", node.getDependencySuccessors());
            if (node instanceof TaskNode) {
                TaskNode taskNode = (TaskNode) node;
                appendLabels(builder, "lifecycle dependencies", taskNode.getLifecycleSuccessors());
                appendLabels(builder, "must run after", taskNode.getMustSuccessors());
                appendLabels(builder, "should run after", taskNode.getShouldSuccessors());
            }
            appendLabels(builder, "finalizes", node.getFinalizingSuccessors());
        }
        appendLabels(builder, "filtered nodes", filteredNodes);
        writeToNewFile(builder.toString());
    }

    private static String groupOf(Node node) {
        return groupOf(node.getGroup());
    }

    private static String groupOf(NodeGroup group) {
        if (group instanceof OrdinalGroup) {
            return "ordinal " + ((OrdinalGroup) group).getOrdinal();
        }
        if (group instanceof FinalizerGroup) {
            FinalizerGroup finalizerGroup = (FinalizerGroup) group;
            return "finalizer " + finalizerGroup.getNode().getStableLabel() + " in " + groupOf(finalizerGroup.getOrdinalGroup());
        }
        if (group instanceof CompositeNodeGroup) {
            CompositeNodeGroup compositeGroup = (CompositeNodeGroup) group;
            List<String> finalizers = new ArrayList<>();
            for (FinalizerGroup finalizerGroup : compositeGroup.getFinalizerGroups()) {
                finalizers.add(groupOf(finalizerGroup));
            }
            Collections.sort(finalizers);
            return "composite of " + groupOf(compositeGroup.getOrdinalGroup()) + " and " + finalizers;
        }
        return group.toString();
    }

    private static String kindOf(Node node) {
        if (node instanceof LocalTaskNode) {
            return "task";
        }
        if (node instanceof TaskInAnotherBuild) {
            return "task-in-another-build";
        }
        if (node instanceof ActionNode) {
            return "action";
        }
        if (node instanceof OrdinalNode) {
            return "ordinal";
        }
        if (node instanceof ResolveMutationsNode) {
            return "resolve-mutations";
        }
        String name = node.getClass().getSimpleName();
        return name.isEmpty() ? node.getClass().getName() : name;
    }

    private static void appendLabels(StringBuilder builder, String title, @Nullable Collection<? extends Node> nodes) {
        if (nodes == null || nodes.isEmpty()) {
            return;
        }
        List<String> labels = new ArrayList<>(nodes.size());
        for (Node node : nodes) {
            labels.add(node.getStableLabel());
        }
        Collections.sort(labels);
        builder.append("    ").append(title).append(":\n");
        for (String label : labels) {
            builder.append("      ").append(label).append('\n');
        }
    }

    private void writeToNewFile(String content) {
        String prefix = "plan-" + buildPath.asString().replaceAll("[^A-Za-z0-9._-]", "_") + "-";
        synchronized (FILE_LOCK) {
            try {
                Files.createDirectories(directory.toPath());
                int count = 0;
                File file;
                do {
                    file = new File(directory, prefix + count + ".txt");
                    count++;
                } while (file.exists());
                Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
            } catch (IOException e) {
                throw UncheckedException.throwAsUncheckedException(e);
            }
        }
    }
}
