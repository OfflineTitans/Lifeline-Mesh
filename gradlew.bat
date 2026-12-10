@rem Gradle wrapper start script for Windows (Lifeline Mesh). Gradle 8.7 comes from gradle\wrapper\gradle-wrapper.properties.
@rem If gradle-wrapper.jar is missing it is downloaded once from the official Gradle repository (tag v8.7.0).
@if "%DEBUG%"=="" @echo off
setlocal
set DIRNAME=%~dp0
if "%DIRNAME%"=="" set DIRNAME=.
set APP_HOME=%DIRNAME%
set WRAPPER_JAR=%APP_HOME%gradle\wrapper\gradle-wrapper.jar
set JAR_URL=https://raw.githubusercontent.com/gradle/gradle/v8.7.0/gradle/wrapper/gradle-wrapper.jar
set WRAPPER_SHA256=cb0da6751c2b753a16ac168bb354870ebb1e162e9083f116729cec9c781156b8

if exist "%WRAPPER_JAR%" goto haveJar
echo gradle-wrapper.jar not found; fetching the official one (v8.7.0)...
powershell -NoProfile -Command "try { [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12; Invoke-WebRequest -UseBasicParsing -Uri '%JAR_URL%' -OutFile '%WRAPPER_JAR%' } catch { exit 1 }"
if not exist "%WRAPPER_JAR%" goto tryGradle
for /f %%H in ('powershell -NoProfile -Command "(Get-FileHash -Algorithm SHA256 '%WRAPPER_JAR%').Hash.ToLower()"') do set ACTUAL=%%H
if /I "%ACTUAL%"=="%WRAPPER_SHA256%" goto haveJar
if "%LIFELINE_SKIP_WRAPPER_CHECKSUM%"=="1" goto haveJar
echo ERROR: gradle-wrapper.jar checksum mismatch. expected %WRAPPER_SHA256% actual %ACTUAL% 1>&2
echo Compare with https://gradle.org/release-checksums/ ; set LIFELINE_SKIP_WRAPPER_CHECKSUM=1 to override. 1>&2
del "%WRAPPER_JAR%"
exit /b 1

:tryGradle
where gradle >NUL 2>&1
if %ERRORLEVEL% == 0 (
  echo Download failed; generating the wrapper with the installed Gradle...
  pushd "%APP_HOME%" & gradle wrapper --gradle-version 8.7 & popd
  if exist "%WRAPPER_JAR%" goto haveJar
)
echo ERROR: could not obtain gradle-wrapper.jar. Open the project in Android Studio, or install Gradle 8.7 and run: gradle wrapper 1>&2
exit /b 1

:haveJar
if defined JAVA_HOME goto findJavaFromJavaHome
set JAVA_EXE=java.exe
goto execute
:findJavaFromJavaHome
set JAVA_EXE=%JAVA_HOME%\bin\java.exe
if exist "%JAVA_EXE%" goto execute
echo ERROR: JAVA_HOME is set to an invalid directory: %JAVA_HOME% 1>&2
exit /b 1

:execute
"%JAVA_EXE%" -Xmx64m -Xms64m "-Dorg.gradle.appname=gradlew" -classpath "%WRAPPER_JAR%" org.gradle.wrapper.GradleWrapperMain %*
endlocal
