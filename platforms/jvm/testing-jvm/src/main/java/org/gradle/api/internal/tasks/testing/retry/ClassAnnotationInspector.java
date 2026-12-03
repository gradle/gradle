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
package org.gradle.api.internal.tasks.testing.retry;

import org.objectweb.asm.AnnotationVisitor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Finds the names of the annotations present on a test class, including {@code @Inherited} annotations of its superclasses.
 */
final class ClassAnnotationInspector {

    private static final Logger LOGGER = LoggerFactory.getLogger(ClassAnnotationInspector.class);

    private final Map<String, Set<String>> annotationsByClass = new HashMap<>();
    private final Map<String, Boolean> inheritedByAnnotation = new HashMap<>();
    private final TestClassReader reader;

    ClassAnnotationInspector(TestClassReader reader) {
        this.reader = reader;
    }

    Set<String> getClassAnnotations(String className) {
        Set<String> annotations = annotationsByClass.get(className);
        if (annotations == null) {
            annotations = reader.readClass(className, ClassAnnotationVisitor::new).orElseGet(() -> {
                LOGGER.warn("Unable to find annotations of {}", className);
                return Collections.emptySet();
            });
            annotationsByClass.put(className, annotations);
        }
        return annotations;
    }

    private boolean isInherited(String annotationClassName) {
        Boolean inherited = inheritedByAnnotation.get(annotationClassName);
        if (inherited == null) {
            inherited = reader.readClass(annotationClassName, InheritedAnnotationVisitor::new).orElseGet(() -> {
                LOGGER.warn("Cannot determine whether @{} is inherited", annotationClassName);
                return false;
            });
            inheritedByAnnotation.put(annotationClassName, inherited);
        }
        return inherited;
    }

    private static String descriptorToClassName(String descriptor) {
        return descriptor.substring(1, descriptor.length() - 1).replace('/', '.');
    }

    private final class ClassAnnotationVisitor extends TestClassReader.Visitor<Set<String>> {
        private final Set<String> found = new HashSet<>();

        @Override
        Set<String> getResult() {
            return found;
        }

        @Override
        public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
            if (superName != null && !superName.equals("java/lang/Object")) {
                for (String annotation : getClassAnnotations(superName.replace('/', '.'))) {
                    if (isInherited(annotation)) {
                        found.add(annotation);
                    }
                }
            }
        }

        @Override
        public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
            found.add(descriptorToClassName(descriptor));
            return null;
        }
    }

    private static final class InheritedAnnotationVisitor extends TestClassReader.Visitor<Boolean> {
        private boolean inherited;

        @Override
        Boolean getResult() {
            return inherited;
        }

        @Override
        public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
            if (descriptor.equals("Ljava/lang/annotation/Inherited;")) {
                inherited = true;
            }
            return null;
        }
    }
}
