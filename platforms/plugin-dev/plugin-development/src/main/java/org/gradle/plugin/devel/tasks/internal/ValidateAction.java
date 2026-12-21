/*
 * Copyright 2019 the original author or authors.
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

package org.gradle.plugin.devel.tasks.internal;

import com.google.common.collect.ImmutableList;
import com.google.common.io.Files;
import org.gradle.api.Task;
import org.gradle.api.artifacts.transform.CacheableTransform;
import org.gradle.api.artifacts.transform.TransformAction;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.EmptyFileVisitor;
import org.gradle.api.file.FileVisitDetails;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.logging.Logger;
import org.gradle.api.logging.Logging;
import org.gradle.api.model.ReplacedByType;
import org.gradle.api.problems.Problem;
import org.gradle.api.problems.ProblemSpec;
import org.gradle.api.problems.internal.ProblemGroupsInternal;
import org.gradle.api.problems.internal.ProblemsInternal;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.UntrackedTask;
import org.gradle.internal.UncheckedException;
import org.gradle.internal.instantiation.generator.ReplacedTypeInspector;
import org.gradle.internal.reflect.DefaultTypeValidationContext;
import org.gradle.model.internal.asm.AsmConstants;
import org.gradle.work.DisableCachingByDefault;
import org.gradle.workers.WorkAction;
import org.gradle.workers.WorkParameters;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Opcodes;

import javax.inject.Inject;
import java.io.File;
import java.io.IOException;
import java.lang.annotation.Annotation;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import static org.gradle.internal.deprecation.Documentation.userManual;

public abstract class ValidateAction implements WorkAction<ValidateAction.Params> {
    private final static Logger LOGGER = Logging.getLogger(ValidateAction.class);

    public interface Params extends WorkParameters {
        ConfigurableFileCollection getClasses();

        RegularFileProperty getOutputFile();

        Property<Boolean> getEnableStricterValidation();

    }

    @Inject
    public abstract ProblemsInternal getProblems();

    @Override
    public void execute() {
        List<Problem> taskValidationWarnings = new ArrayList<>();
        List<Problem> taskValidationErrors = new ArrayList<>();
        List<Problem> taskValidationFutureErrors = new ArrayList<>();

        Params params = getParameters();

        params.getClasses().getAsFileTree().visit(new ValidationProblemCollector(taskValidationWarnings, taskValidationErrors, taskValidationFutureErrors, params, getProblems()));
        storeResults(taskValidationWarnings, taskValidationErrors, taskValidationFutureErrors, params.getOutputFile(), getProblems().getGroups());
    }

    private static void storeResults(List<Problem> warnings, List<Problem> errors, List<Problem> futureErrors, RegularFileProperty outputFile, ProblemGroupsInternal groups) {
        if (outputFile.isPresent()) {
            File output = outputFile.get().getAsFile();
            try {
                //noinspection ResultOfMethodCallIgnored
                output.createNewFile();
                Files.asCharSink(output, StandardCharsets.UTF_8).write(ValidationProblemSerialization.serialize(warnings, errors, futureErrors, groups));
            } catch (IOException ex) {
                throw new java.io.UncheckedIOException(ex);
            }
        }
    }

    private static class TaskNameCollectorVisitor extends ClassVisitor {
        private final Collection<String> classNames;

        public TaskNameCollectorVisitor(Collection<String> classNames) {
            super(AsmConstants.ASM_LEVEL);
            this.classNames = classNames;
        }

        @Override
        public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
            if ((access & Opcodes.ACC_PUBLIC) != 0) {
                classNames.add(name.replace('/', '.'));
            }
        }
    }

    private static class ValidationProblemCollector extends EmptyFileVisitor {
        private final ClassLoader classLoader;
        private final List<Problem> taskValidationWarnings;
        private final List<Problem> taskValidationErrors;
        private final List<Problem> taskValidationFutureErrors;
        private final Params params;
        private final ProblemsInternal problems;

        public ValidationProblemCollector(List<Problem> taskValidationWarnings, List<Problem> taskValidationErrors, List<Problem> taskValidationFutureErrors, Params params, ProblemsInternal problems) {
            this.classLoader = Thread.currentThread().getContextClassLoader();
            this.taskValidationErrors = taskValidationErrors;
            this.taskValidationFutureErrors = taskValidationFutureErrors;
            this.taskValidationWarnings = taskValidationWarnings;
            this.params = params;
            this.problems = problems;
        }

        @Override
        public void visitFile(FileVisitDetails fileDetails) {
            if (!fileDetails.getPath().endsWith(".class")) {
                return;
            }
            List<String> classNames = getClassNames(fileDetails);
            for (String className : classNames) {
                Class<?> clazz;
                try {
                    clazz = classLoader.loadClass(className);
                } catch (IncompatibleClassChangeError | NoClassDefFoundError | VerifyError | ClassNotFoundException e) {
                    LOGGER.debug("Could not load class: " + className, e);
                    continue;
                }
                collectValidationProblems(clazz, params.getEnableStricterValidation().get());
            }
        }

        private void collectValidationProblems(Class<?> topLevelBean, boolean enableStricterValidation) {
            DefaultTypeValidationContext validationContext = createTypeValidationContext(topLevelBean, enableStricterValidation, problems);
            PropertyValidationAccess.collectValidationProblems(topLevelBean, validationContext);
            validateReplacedType(topLevelBean, validationContext);

            taskValidationWarnings.addAll(validationContext.getWarnings());
            taskValidationErrors.addAll(validationContext.getErrors());
            if (!enableStricterValidation) {
                taskValidationFutureErrors.addAll(validationContext.getSkippedCacheabilityErrors());
                taskValidationFutureErrors.addAll(collectMissingCacheabilityAnnotation(topLevelBean, problems));
            }
        }

        /**
         * Checks that Gradle can implement a type annotated with {@link ReplacedByType}.
         */
        private static void validateReplacedType(Class<?> topLevelBean, DefaultTypeValidationContext validationContext) {
            for (ReplacedTypeInspector.Violation violation : ReplacedTypeInspector.validate(topLevelBean)) {
                validationContext.visitTypeError(problem -> {
                    problem.withAnnotationType(topLevelBean);
                    if (violation.getPropertyName() != null) {
                        problem.forProperty(violation.getPropertyName());
                    }
                    ProblemSpec builder = problem
                        .id(problem.getGradleGroup().getPluginValidation().problemId("Invalid replaced type"))
                        .contextualLabel(violation.getDescription())
                        .documentedAt(userManual("validation_problems", "invalid_replaced_type"))
                        .details("Gradle implements types annotated with @" + ReplacedByType.class.getSimpleName() + " by delegating to the type that replaces them");
                    violation.getSolutions().forEach(builder::solution);
                });
            }
        }

        /**
         * Runs the check for a cacheability annotation, which only stricter validation reports.
         */
        private static List<? extends Problem> collectMissingCacheabilityAnnotation(Class<?> topLevelBean, ProblemsInternal problems) {
            Class<? extends Annotation> cacheableAnnotationClass;
            if (Task.class.isAssignableFrom(topLevelBean)) {
                cacheableAnnotationClass = CacheableTask.class;
            } else if (TransformAction.class.isAssignableFrom(topLevelBean)) {
                cacheableAnnotationClass = CacheableTransform.class;
            } else {
                return ImmutableList.of();
            }
            DefaultTypeValidationContext validationContext = createValidationContext(topLevelBean, true, problems);
            validateCacheabilityAnnotationPresent(topLevelBean, topLevelBean.isAnnotationPresent(cacheableAnnotationClass), cacheableAnnotationClass, validationContext);
            return validationContext.getErrors();
        }

        private static DefaultTypeValidationContext createTypeValidationContext(Class<?> topLevelBean, boolean enableStricterValidation, ProblemsInternal problems) {
            if (Task.class.isAssignableFrom(topLevelBean)) {
                return createValidationContextAndValidateCacheableAnnotations(topLevelBean, CacheableTask.class, enableStricterValidation, problems);
            }
            if (TransformAction.class.isAssignableFrom(topLevelBean)) {
                return createValidationContextAndValidateCacheableAnnotations(topLevelBean, CacheableTransform.class, enableStricterValidation, problems);
            }
            return createValidationContext(topLevelBean, enableStricterValidation, problems);
        }

        private static DefaultTypeValidationContext createValidationContextAndValidateCacheableAnnotations(Class<?> topLevelBean, Class<? extends Annotation> cacheableAnnotationClass, boolean enableStricterValidation, ProblemsInternal problems) {
            boolean cacheable = topLevelBean.isAnnotationPresent(cacheableAnnotationClass);
            DefaultTypeValidationContext validationContext = createValidationContext(topLevelBean, cacheable || enableStricterValidation, problems);
            if (enableStricterValidation) {
                validateCacheabilityAnnotationPresent(topLevelBean, cacheable, cacheableAnnotationClass, validationContext);
            }
            return validationContext;
        }

        private static DefaultTypeValidationContext createValidationContext(Class<?> topLevelBean, boolean reportCacheabilityProblems, ProblemsInternal problems) {
            return DefaultTypeValidationContext.withRootType(topLevelBean, reportCacheabilityProblems, problems);
        }

        private static void validateCacheabilityAnnotationPresent(Class<?> topLevelBean, boolean cacheable, Class<? extends Annotation> cacheableAnnotationClass, DefaultTypeValidationContext validationContext) {
            if (topLevelBean.isInterface()) {
                // Won't validate interfaces
                return;
            }
            if (!cacheable
                && topLevelBean.getAnnotation(DisableCachingByDefault.class) == null
                && topLevelBean.getAnnotation(UntrackedTask.class) == null
            ) {
                boolean isTask = Task.class.isAssignableFrom(topLevelBean);
                String cacheableAnnotation = "@" + cacheableAnnotationClass.getSimpleName();
                String disableCachingAnnotation = "@" + DisableCachingByDefault.class.getSimpleName();
                String untrackedTaskAnnotation = "@" + UntrackedTask.class.getSimpleName();
                String workType = isTask ? "task" : "transform action";
                validationContext.visitTypeError(problem -> {
                        ProblemSpec builder = problem
                            .withAnnotationType(topLevelBean)
                            .id(problem.getGradleGroup().getPluginValidation().problemId("Not cacheable without reason"))
                            .contextualLabel("must be annotated either with " + cacheableAnnotation + " or with " + disableCachingAnnotation)
                            .documentedAt(userManual("validation_problems", "disable_caching_by_default"))
                            .details("The " + workType + " author should make clear why a " + workType + " is not cacheable")
                            .solution("Add " + disableCachingAnnotation + "(because = ...)")
                            .solution("Add " + cacheableAnnotation);
                        if (isTask) {
                            builder.solution("Add " + untrackedTaskAnnotation + "(because = ...)");
                        }
                    }
                );
            }
        }

        private static List<String> getClassNames(FileVisitDetails fileDetails) {
            ClassReader reader = createClassReader(fileDetails);
            List<String> classNames = new ArrayList<>();
            reader.accept(new TaskNameCollectorVisitor(classNames), ClassReader.SKIP_CODE);
            return classNames;
        }

        private static ClassReader createClassReader(FileVisitDetails fileDetails) {
            try {
                return new ClassReader(Files.asByteSource(fileDetails.getFile()).read());
            } catch (IOException e) {
                throw UncheckedException.throwAsUncheckedException(e);
            }
        }
    }
}
