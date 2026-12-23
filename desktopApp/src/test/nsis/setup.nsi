; A small installer for ProtonProgramsTest. It changes the folder that target.txt next to it names.
Unicode true
SilentInstall silent
RequestExecutionLevel admin
Name "Test patch"
OutFile "Setup.exe"
Var Target

Section
  FileOpen $0 "$EXEDIR\target.txt" r
  FileRead $0 $Target
  FileClose $0
  SetOutPath "$Target"
  FileOpen $0 "$Target\script.txt" w
  FileWrite $0 "french"
  FileClose $0
  Delete "$Target\removed.txt"
  CreateDirectory "$Target\data"
  FileOpen $0 "$Target\data\new.txt" w
  FileWrite $0 "new"
  FileClose $0
SectionEnd
