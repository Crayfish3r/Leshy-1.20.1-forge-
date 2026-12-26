@echo off
setlocal
set "ROOT=%~dp0"
set "JAVA=java"
if defined JAVA_HOME set "JAVA=%JAVA_HOME%\bin\java.exe"
"%JAVA%" "%ROOT%tools\BootstrapWrapper.java" "%ROOT%gradle\wrapper\gradle-wrapper.jar"
if errorlevel 1 exit /b 1
"%JAVA%" -classpath "%ROOT%gradle\wrapper\gradle-wrapper.jar" org.gradle.wrapper.GradleWrapperMain -p "%ROOT%." %*
exit /b %errorlevel%
