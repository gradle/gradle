/*
 * Copyright 2023 the original author or authors.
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

package org.gradle.internal.classpath;

public class JavaCallerForCallInterceptionFilteringTest {

    public static void doTestInstrumentation(CallInterceptionFilteringTestReceiver receiver) {
        receiver.testInstrumentation();
    }

    public static void doTestBytecodeUpgrade(CallInterceptionFilteringTestReceiver receiver) {
        receiver.testBytecodeUpgrade();
    }

    public static String doTestInstrumentationViaSuper() {
        SuperCallingReceiver receiver = new SuperCallingReceiver();
        receiver.superTestInstrumentation();
        return receiver.intercepted;
    }

    public static String doTestBytecodeUpgradeViaSuper() {
        SuperCallingReceiver receiver = new SuperCallingReceiver();
        receiver.superTestBytecodeUpgrade();
        return receiver.intercepted;
    }

    public static class SuperCallingReceiver extends CallInterceptionFilteringTestReceiver {
        public void superTestInstrumentation() {
            super.testInstrumentation();
        }

        public void superTestBytecodeUpgrade() {
            super.testBytecodeUpgrade();
        }
    }
}
