#!/bin/sh
# Packs Porda for another PC: sh host-kit/pack.sh
cd "$(dirname "$0")" || exit 1
rm -rf stage; mkdir -p stage/Porda-Host/porda
cp SETUP.bat stage/Porda-Host/; cp setup.ps1 ../server.mjs ../config.json ../start.bat ../background.vbs stage/Porda-Host/porda/; cp -r ../lib ../public ../apk stage/Porda-Host/porda/
rm -f Porda-Host.zip; (cd stage && /c/Windows/System32/tar.exe -a -cf ../Porda-Host.zip Porda-Host); rm -rf stage; ls -la Porda-Host.zip
