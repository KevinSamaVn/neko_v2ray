; Defines: VERSION, SOURCE (folder with the files), OUT
Unicode true
!include MUI2.nsh
!include x64.nsh
!include WinVer.nsh
Name "Neko v2ray"
OutFile "${OUT}"
InstallDir "$PROGRAMFILES64\Neko v2ray"
RequestExecutionLevel admin
SetCompressor /SOLID lzma
!define KEY "Software\Microsoft\Windows\CurrentVersion\Uninstall\NekoV2ray"
!define MUI_ICON "${SOURCE}/../../ui/icon.ico"
!define MUI_UNICON "${SOURCE}/../../ui/icon.ico"
VIProductVersion "${VERSION}.0"
VIAddVersionKey /LANG=0 ProductName "Neko v2ray"
VIAddVersionKey /LANG=0 FileDescription "Neko v2ray"
VIAddVersionKey /LANG=0 FileVersion "${VERSION}"
VIAddVersionKey /LANG=0 LegalCopyright "MPL-2.0"
!insertmacro MUI_PAGE_INSTFILES
!define MUI_FINISHPAGE_RUN "$INSTDIR\Neko.exe"
!insertmacro MUI_PAGE_FINISH
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "Vietnamese"
!insertmacro MUI_LANGUAGE "English"
LangString NEEDS ${LANG_VIETNAMESE} "Neko v2ray cần Windows 10 hoặc 11 bản 64-bit."
LangString NEEDS ${LANG_ENGLISH} "Neko v2ray needs 64-bit Windows 10 or 11."

Function .onInit
  ${IfNot} ${RunningX64}
  ${OrIfNot} ${AtLeastWin10}
    MessageBox MB_ICONSTOP "$(NEEDS)" /SD IDOK
    Abort
  ${EndIf}
  SetRegView 64
FunctionEnd

Section
  ; The folder must not be one that other users can write to: the program runs as administrator.
  StrCpy $INSTDIR "$PROGRAMFILES64\Neko v2ray"
  ${If} ${FileExists} "$INSTDIR\Neko.exe"
    ExecWait '"$INSTDIR\Neko.exe" -quit'
  ${EndIf}
  SetOutPath "$INSTDIR"
  File "${SOURCE}/Neko.exe"
  File "${SOURCE}/wintun.dll"
  File /r "${SOURCE}/licenses"
  WriteUninstaller "$INSTDIR\Uninstall.exe"
  SetShellVarContext all
  CreateShortcut "$SMPROGRAMS\Neko v2ray.lnk" "$INSTDIR\Neko.exe"
  CreateShortcut "$DESKTOP\Neko v2ray.lnk" "$INSTDIR\Neko.exe"
  WriteRegStr HKLM "${KEY}" DisplayName "Neko v2ray"
  WriteRegStr HKLM "${KEY}" DisplayVersion "${VERSION}"
  WriteRegStr HKLM "${KEY}" Publisher "Neko VPN"
  WriteRegStr HKLM "${KEY}" DisplayIcon "$INSTDIR\Neko.exe"
  WriteRegStr HKLM "${KEY}" UninstallString '"$INSTDIR\Uninstall.exe"'
  WriteRegStr HKLM "${KEY}" QuietUninstallString '"$INSTDIR\Uninstall.exe" /S'
  WriteRegDWORD HKLM "${KEY}" NoModify 1
  WriteRegDWORD HKLM "${KEY}" NoRepair 1
SectionEnd

Function un.onInit
  SetRegView 64
FunctionEnd

; The servers and settings of the user in %AppData%\Neko v2ray stay.
Section Uninstall
  ExecWait '"$INSTDIR\Neko.exe" -quit'
  nsExec::Exec '"$SYSDIR\schtasks.exe" /delete /tn "Neko v2ray" /f'
  Delete "$INSTDIR\Neko.exe"
  Delete "$INSTDIR\wintun.dll"
  Delete "$INSTDIR\Uninstall.exe"
  Delete "$INSTDIR\update.exe"
  RMDir /r "$INSTDIR\licenses"
  RMDir "$INSTDIR"
  SetShellVarContext all
  Delete "$SMPROGRAMS\Neko v2ray.lnk"
  Delete "$DESKTOP\Neko v2ray.lnk"
  DeleteRegKey HKLM "${KEY}"
SectionEnd
