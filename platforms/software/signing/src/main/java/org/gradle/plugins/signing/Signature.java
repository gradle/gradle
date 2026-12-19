/*
 * Copyright 2011 the original author or authors.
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
package org.gradle.plugins.signing;

import org.gradle.api.Buildable;
import org.gradle.api.Incubating;
import org.gradle.api.InvalidUserDataException;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.internal.instrumentation.api.annotations.ToBeReplacedByLazyProperty;
import org.gradle.plugins.signing.signatory.Signatory;
import org.gradle.plugins.signing.type.SignatureType;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.util.concurrent.Callable;

import static org.gradle.internal.UncheckedException.uncheckedCall;

/**
 * A digital signature file.
 *
 * @since 1.0
 */
public class Signature {

    /**
     * The specification of how to generate the signature.
     */
    private SignatureSpec signatureSpec;

    /**
     * The artifact that this signature is for, which may be {@code null} if this signature is not for an artifact.
     */
    private final Buildable source;

    private final Callable<File> toSignGenerator;

    Signature(Buildable source, Callable<File> toSign, SignatureSpec signatureSpec) {
        this.toSignGenerator = toSign;
        this.signatureSpec = signatureSpec;
        this.source = source;
    }

    /**
     * The file that is to be signed.
     *
     * @return The file. May be {@code null} if unknown at this time.
     * @since 1.0
     */
    @PathSensitive(PathSensitivity.NONE)
    @InputFile
    @ToBeReplacedByLazyProperty
    public File getToSign() {
        return uncheckedCall(toSignGenerator);
    }

    /**
     * The file for the generated signature, which may not yet exist.
     *
     * <p>The file will be placed alongside the {@link #getToSign() file to sign} with the extension of the {@link #getSignatureType() signature type}.
     *
     * @return The signature file. May be {@code null} if unknown at this time.
     * @see SignatureType#fileFor(File)
     * @since 1.0
     */
    @OutputFile
    @ToBeReplacedByLazyProperty
    public File getFile() {
        final File toSign = getToSign();
        final SignatureType signatureType = getSignatureType();
        return toSign != null && signatureType != null
            ? signatureType.fileFor(toSign)
            : null;
    }

    /**
     * The signatory of this signature file.
     *
     * @return The signatory. May be {@code null} if unknown at this time.
     * @since 1.0
     */
    @Internal("already tracked as part of the Sign task")
    @ToBeReplacedByLazyProperty
    public Signatory getSignatory() {
        return signatureSpec.getSignatory();
    }

    /**
     * The file representation type of the signature.
     *
     * @return The signature type. May be {@code null} if unknown at this time.
     * @since 1.0
     */
    @Internal("already tracked as part of the Sign task")
    @ToBeReplacedByLazyProperty
    public SignatureType getSignatureType() {
        return signatureSpec.getSignatureType();
    }

    /**
     * Sets the signature spec.
     *
     * @since 1.0
     */
    @SuppressWarnings("unused")
    public void setSignatureSpec(SignatureSpec signatureSpec) {
        this.signatureSpec = signatureSpec;
    }

    /**
     * Returns the signature spec.
     *
     * @since 1.0
     */
    @Internal
    @SuppressWarnings("unused")
    @ToBeReplacedByLazyProperty
    public SignatureSpec getSignatureSpec() {
        return signatureSpec;
    }

    @Internal
    Buildable getSource() {
        return source;
    }

    /**
     * Generates the signature file.
     *
     * <p>In order to generate the signature, the {@link #getToSign() file to sign}, {@link #getSignatory() signatory} and
     * {@link #getSignatureType() signature type} must be known (i.e. non {@code null}).</p>
     *
     * @throws InvalidUserDataException if the there is insufficient information available to generate the signature.
     * @since 1.0
     */
    public void generate() {
        Generator generator = getGenerator();
        if (generator == null) {
            return;
        }
        generator.generate();
    }

    @Nullable
    Generator getGenerator() {
        File toSign = getToSign();
        if (toSign == null) {
            if (signatureSpec.isRequired()) {
                throw new InvalidUserDataException("Unable to generate signature as the file to sign has not been specified");
            } else {
                return null;
            }
        }

        Signatory signatory = getSignatory();
        if (signatory == null) {
            if (signatureSpec.isRequired()) {
                throw new InvalidUserDataException("Unable to generate signature for '" + toSign + "' as no signatory is available to sign");
            } else {
                return null;
            }
        }

        SignatureType signatureType = getSignatureType();
        if (signatureType == null) {
            if (signatureSpec.isRequired()) {
                throw new InvalidUserDataException("Unable to generate signature for '" + toSign + "' as no signature type has been configured");
            } else {
                return null;
            }
        }

        return new Generator(signatureType, signatory, toSign);
    }

    /**
     * Configuration-cache compatible signature generator.
     *
     * @since 8.1
     */
    @Incubating
    public static class Generator {

        private final SignatureType signatureType;
        private final Signatory signatory;
        private final File toSign;

        /**
         * Creates a new {@code Generator}.
         *
         * @since 8.1
         */
        public Generator(SignatureType signatureType, Signatory signatory, File toSign) {
            this.signatureType = signatureType;
            this.signatory = signatory;
            this.toSign = toSign;
        }

        /**
         * Returns the to sign.
         *
         * @since 8.1
         */
        @PathSensitive(PathSensitivity.NONE)
        @InputFile
        public File getToSign() {
            return toSign;
        }

        /**
         * Returns the file.
         *
         * @since 8.1
         */
        @OutputFile
        public File getFile() {
            return signatureType.fileFor(toSign);
        }

        /**
         * Generate.
         *
         * @since 8.1
         */
        public void generate() {
            signatureType.sign(signatory, toSign);
        }

    }

}
