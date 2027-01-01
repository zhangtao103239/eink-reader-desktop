@echo off
set DIR=%~dp0..
set JAVA=java
if exist "%DIR%\dist\eink-reader.jar" (
  if exist "%USERPROFILE%\.config\eink-reader\models\qwen_style_int8.onnx" (
    "%JAVA%" -Xmx1400m -Dfile.encoding=UTF-8 -jar "%DIR%\dist\eink-reader.jar" %*
  ) else (
    "%JAVA%" -Xmx256m -Dfile.encoding=UTF-8 -jar "%DIR%\dist\eink-reader.jar" %*
  )
) else (
  echo missing dist\eink-reader.jar
)
