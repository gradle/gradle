/*
 * Copyright 2026 Gradle and contributors.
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

package org.gradle.internal.tools.api.impl;

import org.jspecify.annotations.Nullable;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.RecordComponentVisitor;
import org.objectweb.asm.Type;
import org.objectweb.asm.TypePath;
import org.objectweb.asm.signature.SignatureReader;
import org.objectweb.asm.signature.SignatureVisitor;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;

/**
 * Collects the internal names of the classes that the declarations of a class refer to: its supertypes, the types of its
 * members, their generic signatures and their annotations.
 */
public class ReferencedClassCollector extends ClassVisitor {

    private final Set<String> referencedClasses = new HashSet<>();
    private final AnnotationVisitor annotationCollector = new AnnotationCollector();

    public ReferencedClassCollector() {
        super(Opcodes.ASM9);
    }

    public Set<String> getReferencedClasses() {
        return referencedClasses;
    }

    @Override
    public void visit(int version, int access, String name, @Nullable String signature, @Nullable String superName, String @Nullable [] interfaces) {
        addInternalName(superName);
        addInternalNames(interfaces);
        addSignature(signature);
    }

    @Override
    public void visitPermittedSubclass(String permittedSubclass) {
        addInternalName(permittedSubclass);
    }

    @Override
    public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
        return annotation(descriptor);
    }

    @Override
    public AnnotationVisitor visitTypeAnnotation(int typeRef, @Nullable TypePath typePath, String descriptor, boolean visible) {
        return annotation(descriptor);
    }

    @Override
    public RecordComponentVisitor visitRecordComponent(String name, String descriptor, @Nullable String signature) {
        addType(Type.getType(descriptor));
        addSignature(signature);
        return new RecordComponentVisitor(Opcodes.ASM9) {
            @Override
            public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
                return annotation(descriptor);
            }

            @Override
            public AnnotationVisitor visitTypeAnnotation(int typeRef, @Nullable TypePath typePath, String descriptor, boolean visible) {
                return annotation(descriptor);
            }
        };
    }

    @Override
    public FieldVisitor visitField(int access, String name, String descriptor, @Nullable String signature, @Nullable Object value) {
        addType(Type.getType(descriptor));
        addSignature(signature);
        return new FieldVisitor(Opcodes.ASM9) {
            @Override
            public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
                return annotation(descriptor);
            }

            @Override
            public AnnotationVisitor visitTypeAnnotation(int typeRef, @Nullable TypePath typePath, String descriptor, boolean visible) {
                return annotation(descriptor);
            }
        };
    }

    @Override
    public MethodVisitor visitMethod(int access, String name, String descriptor, @Nullable String signature, String @Nullable [] exceptions) {
        addType(Type.getMethodType(descriptor));
        addSignature(signature);
        addInternalNames(exceptions);
        return new MethodVisitor(Opcodes.ASM9) {
            @Override
            public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
                return annotation(descriptor);
            }

            @Override
            public AnnotationVisitor visitTypeAnnotation(int typeRef, @Nullable TypePath typePath, String descriptor, boolean visible) {
                return annotation(descriptor);
            }

            @Override
            public AnnotationVisitor visitParameterAnnotation(int parameter, String descriptor, boolean visible) {
                return annotation(descriptor);
            }

            @Override
            public AnnotationVisitor visitAnnotationDefault() {
                return annotationCollector;
            }
        };
    }

    private AnnotationVisitor annotation(String descriptor) {
        addType(Type.getType(descriptor));
        return annotationCollector;
    }

    private void addInternalNames(String @Nullable [] internalNames) {
        if (internalNames != null) {
            for (String internalName : internalNames) {
                addInternalName(internalName);
            }
        }
    }

    private void addInternalName(@Nullable String internalName) {
        if (internalName != null) {
            referencedClasses.add(internalName);
        }
    }

    private void addType(Type type) {
        switch (type.getSort()) {
            case Type.ARRAY:
                addType(type.getElementType());
                break;
            case Type.OBJECT:
                referencedClasses.add(type.getInternalName());
                break;
            case Type.METHOD:
                addType(type.getReturnType());
                for (Type argumentType : type.getArgumentTypes()) {
                    addType(argumentType);
                }
                break;
            default:
                break;
        }
    }

    private void addSignature(@Nullable String signature) {
        if (signature != null) {
            new SignatureReader(signature).accept(new SignatureCollector());
        }
    }

    private class AnnotationCollector extends AnnotationVisitor {
        AnnotationCollector() {
            super(Opcodes.ASM9);
        }

        @Override
        public void visit(@Nullable String name, Object value) {
            if (value instanceof Type) {
                addType((Type) value);
            }
        }

        @Override
        public void visitEnum(@Nullable String name, String descriptor, String value) {
            addType(Type.getType(descriptor));
        }

        @Override
        public AnnotationVisitor visitAnnotation(@Nullable String name, String descriptor) {
            addType(Type.getType(descriptor));
            return this;
        }

        @Override
        public AnnotationVisitor visitArray(@Nullable String name) {
            return this;
        }
    }

    /**
     * A signature names a nested class of a parameterized class by its simple name, after the type arguments of the
     * enclosing class, so the names of the class types being visited are tracked to build its internal name.
     */
    private class SignatureCollector extends SignatureVisitor {
        private final Deque<String> classTypes = new ArrayDeque<>();

        SignatureCollector() {
            super(Opcodes.ASM9);
        }

        @Override
        public void visitClassType(String name) {
            classTypes.push(name);
            referencedClasses.add(name);
        }

        @Override
        public void visitInnerClassType(String name) {
            String innerClass = classTypes.pop() + '$' + name;
            classTypes.push(innerClass);
            referencedClasses.add(innerClass);
        }

        @Override
        public void visitEnd() {
            classTypes.pop();
        }
    }
}
