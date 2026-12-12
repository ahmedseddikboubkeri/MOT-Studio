@echo off
setlocal
cd /d "%~dp0"

echo [1/3] Recherche de JavaFX dans votre Java 8...
set "JH="
for /f "tokens=1,* delims==" %%a in ('java -XshowSettings:properties -version 2^>^&1 ^| findstr /c:"java.home"') do set "JH=%%b"
if not defined JH goto nojava
set "JH=%JH:~1%"
set "JFX=%JH%\lib\ext\jfxrt.jar"
if not exist "%JFX%" set "JFX=%JH%\jre\lib\ext\jfxrt.jar"
if not exist "%JFX%" goto nofx
echo JavaFX : %JFX%

echo [2/3] Compilation...
if exist out rmdir /s /q out
mkdir out\mot
javac --release 8 -encoding UTF-8 -cp "%JFX%" -d out src\main\java\mot\*.java
if errorlevel 1 goto fail
copy /y src\main\resources\mot\app.css out\mot\ >nul

echo [3/3] Lancement de MOT Studio...
java -cp "out;%JFX%" mot.Launcher
goto end

:nojava
echo Java est introuvable. Verifiez que la commande "java -version" fonctionne.
goto end

:nofx
echo Le fichier jfxrt.jar est introuvable dans : %JH%
echo Votre Java 8 ne contient pas JavaFX. Envoyez ce message pour obtenir une autre solution.
goto end

:fail
echo La compilation a echoue. Copiez le message d'erreur ci-dessus.

:end
pause
