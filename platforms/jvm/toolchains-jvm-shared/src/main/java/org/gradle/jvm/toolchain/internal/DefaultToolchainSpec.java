/*
 * Copyright 2020 the original author or authors.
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

package org.gradle.jvm.toolchain.internal;

import org.gradle.api.JavaVersion;
import org.gradle.api.internal.provider.PropertyFactory;
import org.gradle.api.provider.Property;
import org.gradle.jvm.toolchain.JavaLanguageVersion;
import org.gradle.jvm.toolchain.JvmImplementation;
import org.gradle.jvm.toolchain.JvmVendorSpec;
import org.jspecify.annotations.Nullable;

import javax.inject.Inject;
import java.util.Objects;

public class DefaultToolchainSpec implements JavaToolchainSpecInternal {

    private final Property<JavaLanguageVersion> version;
    private final Property<JvmVendorSpec> vendor;
    private final Property<JvmImplementation> implementation;
    private final Property<String> implementationVersion;
    private final Property<Boolean> nativeImageCapable;

    public static class Key implements JavaToolchainSpecInternal.Key {
        private final JavaLanguageVersion languageVersion;
        private final JvmVendorSpec vendor;
        private final JvmImplementation implementation;
        private final String implementationVersion;
        private final boolean nativeImageCapable;

        public Key(@Nullable JavaLanguageVersion languageVersion, @Nullable JvmVendorSpec vendor, @Nullable JvmImplementation implementation, @Nullable String implementationVersion, boolean nativeImageCapable) {
            this.languageVersion = languageVersion;
            this.vendor = vendor;
            this.implementation = implementation;
            this.implementationVersion = implementationVersion;
            this.nativeImageCapable = nativeImageCapable;
        }

        @Override
        public boolean equals(@Nullable Object o) {
            if (this == o) {
                return true;
            }
            if (o == null || getClass() != o.getClass()) {
                return false;
            }
            Key that = (Key) o;
            return Objects.equals(languageVersion, that.languageVersion)
                && Objects.equals(vendor, that.vendor)
                && Objects.equals(implementation, that.implementation)
                && Objects.equals(implementationVersion, that.implementationVersion)
                && nativeImageCapable == that.nativeImageCapable;
        }

        @Override
        public int hashCode() {
            return Objects.hash(languageVersion, vendor, implementation, implementationVersion, nativeImageCapable);
        }

        @Override
        public String toString() {
            return "DefaultKey{" +
                "languageVersion=" + languageVersion +
                ", vendor=" + vendor +
                ", implementation=" + implementation +
                ", implementationVersion=" + implementationVersion +
                ", nativeImageCapable=" + nativeImageCapable +
                '}';
        }
    }

    @SuppressWarnings("this-escape")
    @Inject
    public DefaultToolchainSpec(PropertyFactory propertyFactory) {
        version = propertyFactory.property(JavaLanguageVersion.class);
        vendor = propertyFactory.property(JvmVendorSpec.class);
        implementation = propertyFactory.property(JvmImplementation.class);
        implementationVersion = propertyFactory.property(String.class);
        nativeImageCapable = propertyFactory.property(Boolean.class);

        getVendor().convention(getConventionVendor());
        getImplementation().convention(getConventionImplementation());
        getLanguageVersion().convention(getImplementationVersion().map(v ->
            JavaLanguageVersion.of(JavaVersion.toVersion(v).getMajorVersion())));
    }

    @Override
    public Property<JavaLanguageVersion> getLanguageVersion() {
        return version;
    }

    @Override
    public Property<JvmVendorSpec> getVendor() {
        return vendor;
    }

    @Override
    public Property<JvmImplementation> getImplementation() {
        return implementation;
    }

    @Override
    public Property<String> getImplementationVersion() {
        return implementationVersion;
    }

    @Override
    public Property<Boolean> getNativeImageCapable() {
        return nativeImageCapable;
    }

    @Override
    public JavaToolchainSpecInternal.Key toKey() {
        return new Key(getLanguageVersion().getOrNull(), getVendor().getOrNull(), getImplementation().getOrNull(), getImplementationVersion().getOrNull(), nativeImageCapable.getOrElse(false));
    }

    @Override
    public boolean isConfigured() {
        return getLanguageVersion().isPresent();
    }

    @SuppressWarnings("deprecation")
    @Override
    public boolean isValid() {
        return (getLanguageVersion().isPresent() || isSecondaryPropertiesUnchanged()) && getLanguageVersion().getOrNull() != DefaultJavaLanguageVersion.UNKNOWN;
    }

    private boolean isSecondaryPropertiesUnchanged() {
        return Objects.equals(getConventionVendor(), getVendor().getOrNull()) &&
            Objects.equals(getConventionImplementation(), getImplementation().getOrNull());
    }

    @Override
    public String toString() {
        return getDisplayName();
    }

    private static JvmVendorSpec getConventionVendor() {
        return DefaultJvmVendorSpec.any();
    }

    private static JvmImplementation getConventionImplementation() {
        return JvmImplementation.VENDOR_SPECIFIC;
    }
}
