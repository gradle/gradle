/*
 * Copyright 2016 the original author or authors.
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

import org.gradle.internal.tools.api.ApiMemberWriter;
import org.jspecify.annotations.Nullable;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.ModuleVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.RecordComponentVisitor;
import org.objectweb.asm.TypePath;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;

import static org.objectweb.asm.Opcodes.ACC_ANNOTATION;
import static org.objectweb.asm.Opcodes.ACC_FINAL;
import static org.objectweb.asm.Opcodes.ACC_PRIVATE;
import static org.objectweb.asm.Opcodes.ACC_PROTECTED;
import static org.objectweb.asm.Opcodes.ACC_PUBLIC;
import static org.objectweb.asm.Opcodes.ACC_SUPER;

/**
 * Visits each {@link Member} of a given class and selects only those members that
 * are part of its API.
 * Selected members are delegated to an adapter that determines how to further
 * process those members (e.g. stripping out method bodies), and how to write a
 * new "API class" with them.
 */
public class ApiMemberSelector extends ClassVisitor {

    private Set<MethodMember> methods;
    private final SortedSet<FieldMember> fields = new TreeSet<>();
    private final SortedSet<InnerClassMember> innerClasses = new TreeSet<>();

    private final String className;
    private final ApiMemberWriter apiMemberWriter;
    private final boolean apiIncludesPackagePrivateMembers;
    private final Set<String> referencedClasses;
    private boolean ignoredInnerClassOfOtherClass;

    private boolean isInnerClass;
    private ClassMember classMember;
    private boolean thisClassIsPrivateInnerClass;

    public ApiMemberSelector(String className, ApiMemberWriter apiMemberWriter, boolean apiIncludesPackagePrivateMembers) {
        this(className, apiMemberWriter, apiIncludesPackagePrivateMembers, Collections.emptySet());
    }

    /**
     * @param referencedClasses the classes that the API of the class refers to, see {@link ReferencedClassCollector}:
     * the nested classes among them, and their enclosing classes, are kept in the inner classes of the API class
     */
    public ApiMemberSelector(String className, ApiMemberWriter apiMemberWriter, boolean apiIncludesPackagePrivateMembers, Set<String> referencedClasses) {
        super(Opcodes.ASM9);
        this.className = className;
        this.apiMemberWriter = apiMemberWriter;
        this.apiIncludesPackagePrivateMembers = apiIncludesPackagePrivateMembers;
        this.referencedClasses = referencedClasses;
    }

    /**
     * Whether a nested class of another class was left out of the inner classes of the API class. The API of the class
     * may still refer to it, which is known only once the API class is written.
     */
    public boolean hasIgnoredInnerClassOfOtherClass() {
        return ignoredInnerClassOfOtherClass;
    }

    public boolean isPrivateInnerClass() {
        return thisClassIsPrivateInnerClass;
    }

    @Initializer
    @Override
    public void visit(int version, int access, String name, @Nullable String signature, @Nullable String superName, String @Nullable [] interfaces) {
        super.visit(version, access, name, signature, superName, interfaces);
        classMember = new ClassMember(version, access, name, signature, superName, interfaces);
        isInnerClass = (access & ACC_SUPER) == ACC_SUPER;
        if ((access & ACC_ANNOTATION) == ACC_ANNOTATION) {
            // Kotlin binds positional annotation arguments by member declaration order
            methods = new LinkedHashSet<>();
        } else {
            methods = new TreeSet<>();
        }
    }

    @Override
    public ModuleVisitor visitModule(String name, int access, @Nullable String version) {
        return apiMemberWriter.writeModule(name, access, version);
    }

    @Override
    public void visitEnd() {
        super.visitEnd();

        apiMemberWriter.writeClass(classMember, methods, fields, innerClasses);
    }

    @Override
    public AnnotationVisitor visitAnnotation(String desc, boolean visible) {
        AnnotationMember ann = new AnnotationMember(desc, visible);
        classMember.addAnnotation(ann);
        return new SortingAnnotationVisitor(ann, super.visitAnnotation(desc, visible));
    }

    @Override
    public AnnotationVisitor visitTypeAnnotation(int typeRef, @Nullable TypePath typePath, String desc, boolean visible) {
        TypeAnnotationMember ann = new TypeAnnotationMember(desc, visible, typeRef, typePath);
        classMember.addTypeAnnotation(ann);
        return new SortingAnnotationVisitor(ann, super.visitTypeAnnotation(typeRef, typePath, desc, visible));
    }

    @Nullable
    @Override
    public MethodVisitor visitMethod(int access, String name, String desc, @Nullable String signature, String @Nullable [] exceptions) {
        if ("<clinit>".equals(name)) {
            // discard static initializers
            return null;
        }
        if (isCandidateApiMember(access, apiIncludesPackagePrivateMembers) || ("<init>".equals(name) && isInnerClass)) {
            final MethodMember methodMember = new MethodMember(access, name, desc, signature, exceptions);
            methods.add(methodMember);
            return new MethodVisitor(Opcodes.ASM9) {
                @Override
                public void visitParameter(@Nullable String name, int access) {
                    methodMember.addParameter(new ParameterMember(name, access));
                    super.visitParameter(name, access);
                }

                @Override
                public AnnotationVisitor visitAnnotation(String desc, boolean visible) {
                    AnnotationMember ann = new AnnotationMember(desc, visible);
                    methodMember.addAnnotation(ann);
                    return new SortingAnnotationVisitor(ann, super.visitAnnotation(desc, visible));
                }

                @Override
                public AnnotationVisitor visitTypeAnnotation(int typeRef, @Nullable TypePath typePath, String desc, boolean visible) {
                    // The extracted class writes the thrown exceptions sorted, so a THROWS type
                    // reference of the original class points at the wrong exception.
                    int writtenTypeRef = methodMember.mapTypeReferenceToWrittenExceptionOrder(typeRef);
                    TypeAnnotationMember ann = new TypeAnnotationMember(desc, visible, writtenTypeRef, typePath);
                    methodMember.addTypeAnnotation(ann);
                    return new SortingAnnotationVisitor(ann, super.visitTypeAnnotation(typeRef, typePath, desc, visible));
                }

                @Override
                public AnnotationVisitor visitAnnotationDefault() {
                    return new AnnotationDefaultVisitor(methodMember);
                }

                @Override
                public AnnotationVisitor visitParameterAnnotation(int parameter, String desc, boolean visible) {
                    ParameterAnnotationMember ann = new ParameterAnnotationMember(desc, visible, parameter);
                    methodMember.addParameterAnnotation(ann);
                    return new SortingAnnotationVisitor(ann, super.visitParameterAnnotation(parameter, desc, visible));
                }
            };
        }
        return null;
    }

    @Nullable
    @Override
    public FieldVisitor visitField(int access, String name, String desc, @Nullable String signature, @Nullable Object value) {
        if (isCandidateApiMember(access, apiIncludesPackagePrivateMembers)) {
            // the compiler inlines the constant value of a final field into the classes that read it, whether the field is static or not
            Object keepValue = (access & ACC_FINAL) == ACC_FINAL ? value : null;
            final FieldMember fieldMember = new FieldMember(access, name, signature, desc, keepValue);
            fields.add(fieldMember);
            return new FieldVisitor(Opcodes.ASM9) {
                @Override
                public AnnotationVisitor visitAnnotation(String desc, boolean visible) {
                    AnnotationMember ann = new AnnotationMember(desc, visible);
                    fieldMember.addAnnotation(ann);
                    return new SortingAnnotationVisitor(ann, super.visitAnnotation(desc, visible));
                }

                @Override
                public AnnotationVisitor visitTypeAnnotation(int typeRef, @Nullable TypePath typePath, String desc, boolean visible) {
                    TypeAnnotationMember ann = new TypeAnnotationMember(desc, visible, typeRef, typePath);
                    fieldMember.addTypeAnnotation(ann);
                    return new SortingAnnotationVisitor(ann, super.visitTypeAnnotation(typeRef, typePath, desc, visible));
                }
            };
        }
        return null;
    }

    @Override
    public RecordComponentVisitor visitRecordComponent(String name, String descriptor, @Nullable String signature) {
        // Record components are always part of the API: their order determines the parameter order
        // of the canonical constructor and the binding order of a record pattern.
        RecordComponentMember recordComponent = new RecordComponentMember(name, descriptor, signature);
        classMember.getRecordComponents().add(recordComponent);
        return new RecordComponentVisitor(Opcodes.ASM9) {
            @Override
            public AnnotationVisitor visitAnnotation(String desc, boolean visible) {
                AnnotationMember ann = new AnnotationMember(desc, visible);
                recordComponent.addAnnotation(ann);
                return new SortingAnnotationVisitor(ann, super.visitAnnotation(desc, visible));
            }

            @Override
            public AnnotationVisitor visitTypeAnnotation(int typeRef, @Nullable TypePath typePath, String desc, boolean visible) {
                TypeAnnotationMember ann = new TypeAnnotationMember(desc, visible, typeRef, typePath);
                recordComponent.addTypeAnnotation(ann);
                return new SortingAnnotationVisitor(ann, super.visitTypeAnnotation(typeRef, typePath, desc, visible));
            }
        };
    }

    @Override
    public void visitInnerClass(String name, @Nullable String outerName, @Nullable String innerName, int access) {
        boolean privateInnerClass = (access & ACC_PRIVATE) != 0;
        if (name.equals(className) && privateInnerClass) {
            thisClassIsPrivateInnerClass = true;
        }
        if (outerName == null || innerName == null || privateInnerClass) {
            // A local, anonymous class or a private inner class - ignore the reference
            return;
        }
        if (!apiIncludesPackagePrivateMembers && isPackagePrivateMember(access)) {
            return;
        }
        if (!name.equals(className) && !className.equals(outerName) && !className.startsWith(name + "$") && !isReferenced(name)) {
            // A nested class of another class, listed here because this class refers to it. Unless the API of this
            // class refers to it, the reference comes from a method body or a private member, and is not part of the API
            ignoredInnerClassOfOtherClass = true;
            return;
        }

        innerClasses.add(new InnerClassMember(access, name, outerName, innerName));
        super.visitInnerClass(name, outerName, innerName, access);
    }

    private boolean isReferenced(String innerClassName) {
        if (referencedClasses.contains(innerClassName)) {
            return true;
        }
        // an enclosing class of a referenced class
        String prefix = innerClassName + "$";
        for (String referencedClass : referencedClasses) {
            if (referencedClass.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void visitPermittedSubclass(String permittedSubclass) {
        classMember.getPermittedSubclasses().add(permittedSubclass);
        super.visitPermittedSubclass(permittedSubclass);
    }

    public static boolean isCandidateApiMember(int access, boolean apiIncludesPackagePrivateMembers) {
        return isPublicMember(access)
            || isProtectedMember(access)
            || (apiIncludesPackagePrivateMembers && isPackagePrivateMember(access));
    }

    private static boolean isPublicMember(int access) {
        return (access & ACC_PUBLIC) == ACC_PUBLIC;
    }

    private static boolean isProtectedMember(int access) {
        return (access & ACC_PROTECTED) == ACC_PROTECTED;
    }

    private static boolean isPackagePrivateMember(int access) {
        return (access & (ACC_PUBLIC | ACC_PROTECTED | ACC_PRIVATE)) == 0;
    }

    private static String nameOrValue(@Nullable String name) {
        return name == null ? "value" : name;
    }

    private static class AnnotationDefaultVisitor extends AnnotationVisitor {
        private final MethodMember methodMember;

        public AnnotationDefaultVisitor(MethodMember methodMember) {
            super(Opcodes.ASM9);
            this.methodMember = methodMember;
        }

        @Override
        public void visit(String name, Object value) {
            super.visit(name, value);
            methodMember.setAnnotationDefaultValue(new SimpleAnnotationValue(nameOrValue(name), value));
        }

        @Override
        public void visitEnum(String name, String descriptor, String value) {
            super.visitEnum(name, descriptor, value);
            methodMember.setAnnotationDefaultValue(new EnumAnnotationValue(nameOrValue(name), value, descriptor));
        }

        @Override
        public AnnotationVisitor visitAnnotation(String name, String descriptor) {
            AnnotationMember annotation = new AnnotationMember(descriptor, true);
            methodMember.setAnnotationDefaultValue(
                new AnnotationAnnotationValue(nameOrValue(name), annotation)
            );
            return new SortingAnnotationVisitor(annotation, super.visitAnnotation(name, descriptor));
        }

        @Override
        @SuppressWarnings("rawtypes")
        public AnnotationVisitor visitArray(@Nullable String name) {
            methodMember.setAnnotationDefaultValue(new ArrayAnnotationValue(nameOrValue(name), new AnnotationValue[0]));
            return super.visitArray(name);
        }
    }
}
