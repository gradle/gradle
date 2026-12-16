/*
 * Copyright 2015 the original author or authors.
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

package org.gradle.api.plugins.antlr.internal;

import com.google.common.collect.Lists;
import org.gradle.api.InvalidUserDataException;
import org.gradle.api.file.FileCollection;
import org.gradle.api.plugins.antlr.AntlrTask;
import org.gradle.internal.deprecation.Documentation;

import java.io.File;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import static org.gradle.api.plugins.antlr.internal.AntlrSpec.PACKAGE_ARG;

public class AntlrSpecFactory {

    public AntlrSpec create(AntlrTask antlrTask, Set<File> grammarFiles, FileCollection sourceSetDirectories) {
        File outputDirectory = antlrTask.getOutputDirectory();
        List<String> arguments = Lists.newLinkedList(antlrTask.getArguments());

        if (antlrTask.isTrace() && !arguments.contains("-trace")) {
            arguments.add("-trace");
        }
        if (antlrTask.isTraceLexer() && !arguments.contains("-traceLexer")) {
            arguments.add("-traceLexer");
        }
        if (antlrTask.isTraceParser() && !arguments.contains("-traceParser")) {
            arguments.add("-traceParser");
        }
        if (antlrTask.isTraceTreeWalker() && !arguments.contains("-traceTreeWalker")) {
            arguments.add("-traceTreeWalker");
        }
        if (arguments.contains(PACKAGE_ARG)) {
            InvalidUserDataException failure = new InvalidUserDataException("Setting the '" + PACKAGE_ARG + "' argument directly on AntlrTask is not supported.");
            failure.addResolution("Use the 'packageName' property of the AntlrTask to specify the package name instead.");
            failure.addResolution(Documentation.dslReference(AntlrTask.class, "packageName").getConsultDocumentationMessage());
            throw failure;
        }
        if (antlrTask.getPackageName().isPresent()) {
            String packageName = antlrTask.getPackageName().get();
            arguments.add(PACKAGE_ARG);
            arguments.add(packageName);
            outputDirectory = new File(outputDirectory, packageName.replace('.', '/'));
        }
        Set<File> sourceSetDirectoriesFiles;
        if (sourceSetDirectories == null) {
            sourceSetDirectoriesFiles = Collections.emptySet();
        } else {
            sourceSetDirectoriesFiles = sourceSetDirectories.getFiles();
        }

        return new AntlrSpec(arguments, grammarFiles, sourceSetDirectoriesFiles, outputDirectory, antlrTask.getMaxHeapSize());
    }
}
