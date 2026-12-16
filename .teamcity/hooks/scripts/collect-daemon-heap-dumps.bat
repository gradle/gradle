@echo off
@rem
@rem Copyright 2026 the original author or authors.
@rem
@rem Licensed under the Apache License, Version 2.0 (the "License");
@rem you may not use this file except in compliance with the License.
@rem You may obtain a copy of the License at
@rem
@rem      http://www.apache.org/licenses/LICENSE-2.0
@rem
@rem Unless required by applicable law or agreed to in writing, software
@rem distributed under the License is distributed on an "AS IS" BASIS,
@rem WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
@rem See the License for the specific language governing permissions and
@rem limitations under the License.

setlocal
if defined GRADLE_USER_HOME (set "USER_HOME=%GRADLE_USER_HOME%") else (set "USER_HOME=%USERPROFILE%\.gradle")
for /D %%V in ("%USER_HOME%\daemon\*") do (
    for %%F in ("%%~V\java_pid*.hprof") do (
        if not exist "build\daemon-heapdumps" mkdir "build\daemon-heapdumps"
        echo Moving daemon heap dump %%~F to build\daemon-heapdumps
        move /Y "%%~F" "build\daemon-heapdumps\" >nul || echo Failed to move %%~F
    )
)
exit /b 0
