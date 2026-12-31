#!/bin/bash
# Compila, junta Java e mpv numa pasta e faz o instalador de um arquivo só. Saída em pacote/.
set -e  # precisa de: JAVA_HOME com o JDK 17, e libmpv-2.dll em baixado/mpv. Antes: python traz.py e, em app/, gradle libs
cd "$(dirname "$0")"; JB="$JAVA_HOME/bin"; L=app/build/libs-prontas; V="1.0 beta 2"; N=1.0.1
rm -rf pacote; mkdir -p pacote/jar
for j in $L/*.jar; do [ "$(basename $j)" = sintonia-windows.jar ] || cp "$j" pacote/jar/; done
"$JB/jar" cf pacote/jar/sintonia-tv.jar -C app/build/classes/kotlin/main . -C app/build/resources/main .
python - <<'X'
from PIL import Image
Image.open('instalador/icone.png').convert('RGBA').resize((288,288),Image.LANCZOS).save('pacote/logo.png')
Image.open('instalador/icone.png').convert('RGBA').resize((256,256),Image.LANCZOS).save('pacote/icone.ico',sizes=[(16,16),(24,24),(32,32),(48,48),(64,64),(128,128),(256,256)])
X
"$JB/jpackage" --type app-image --name "Sintonia Windows" --app-version $N --vendor "B@rão" --description "Sintonia Windows" --icon pacote/icone.ico --input pacote/jar --main-jar sintonia-tv.jar --main-class tv.sintonia.janela.MainKt --dest pacote \
  --add-modules java.base,java.compiler,java.desktop,java.instrument,java.logging,java.sql,java.naming,java.management,jdk.management,jdk.httpserver,jdk.unsupported,jdk.crypto.ec,jdk.charsets,jdk.localedata,jdk.accessibility --jlink-options "--strip-debug --no-header-files --no-man-pages --compress=0 --include-locales=pt,en" --java-options -Xmx1g --java-options -Dfile.encoding=UTF-8
P="pacote/Sintonia Windows"; mkdir -p "$P/mpv"; cp baixado/mpv/libmpv-2.dll "$P/mpv/"; cp instalador/LICENCAS.txt "$P/"
CSC=/c/Windows/Microsoft.NET/Framework64/v4.0.30319/csc.exe; R="-nologo -codepage:65001 -target:winexe -win32icon:pacote\\icone.ico -r:System.IO.Compression.dll -r:System.Windows.Forms.dll -r:System.Drawing.dll -r:Microsoft.CSharp.dll -r:System.Core.dll -resource:pacote\\logo.png,logo.png -resource:app\\src\\main\\resources\\font\\outfit_regular.ttf,outfit_regular.ttf -resource:app\\src\\main\\resources\\font\\outfit_semibold.ttf,outfit_semibold.ttf"
export MSYS2_ARG_CONV_EXCL='*'
$CSC $R "-out:pacote\\Sintonia Windows\\Remover o Sintonia Windows.exe" instalador\\Instalar.cs
python - <<'X'
import zipfile,os
b='pacote/Sintonia Windows'
with zipfile.ZipFile('pacote/pacote.zip','w',zipfile.ZIP_DEFLATED,compresslevel=6) as z:
    for r,_,f in os.walk(b):
        for n in f: p=os.path.join(r,n); z.write(p,os.path.relpath(p,b))
X
$CSC $R -resource:pacote\\pacote.zip,pacote.zip "-out:pacote\\Sintonia 1 beta 2.exe" instalador\\Instalar.cs
ls -la pacote/*.exe; du -sh "$P"
