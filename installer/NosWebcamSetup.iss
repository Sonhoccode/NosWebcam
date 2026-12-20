#define MyAppName "NosWebcam Studio"
#define MyAppVersion "1.0.1"
#define MyAppPublisher "NosWebcam"
#define MyAppExeName "NosWebcamManager.exe"
#define PublishDir "..\pc-webcam-manager\bin\Release\net8.0-windows\win-x64\publish"

[Setup]
AppId={{8D6B4A2E-5F14-4C93-9A71-3E2B9D6C4A10}
AppName={#MyAppName}
AppVersion={#MyAppVersion}
AppPublisher={#MyAppPublisher}
DefaultDirName={autopf}\NosWebcam Studio
DefaultGroupName={#MyAppName}
AllowNoIcons=yes
PrivilegesRequired=admin
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
OutputDir=..\releases
OutputBaseFilename=NosWebcam-Setup-v{#MyAppVersion}
SetupIconFile=..\pc-webcam-manager\Assets\noswebcam.ico
WizardStyle=modern
WizardImageFile=assets\wizard-sidebar.bmp
WizardSmallImageFile=assets\wizard-small.bmp
Compression=lzma2/ultra64
SolidCompression=yes
UninstallDisplayIcon={app}\{#MyAppExeName}

[Languages]
Name: "english"; MessagesFile: "compiler:Default.isl"
Name: "vietnamese"; MessagesFile: "languages\Vietnamese.isl"

[CustomMessages]
english.CreateDesktopIcon=Create a desktop shortcut
vietnamese.CreateDesktopIcon=Tạo biểu tượng ngoài màn hình chính (Desktop)
english.LaunchAfterInstall=Launch NosWebcam Studio after installation
vietnamese.LaunchAfterInstall=Khởi chạy NosWebcam Studio sau khi cài đặt xong
english.RegisterDriverStatus=Registering Unity Video Capture driver...
vietnamese.RegisterDriverStatus=Đang đăng ký driver Unity Video Capture...
english.ConfigureFirewallStatus=Configuring Windows Firewall for LAN streaming...
vietnamese.ConfigureFirewallStatus=Đang cấu hình tường lửa Windows cho mạng LAN...

[Tasks]
Name: "desktopicon"; Description: "{cm:CreateDesktopIcon}"; GroupDescription: "{cm:AdditionalIcons}"; Flags: unchecked

[Files]
Source: "{#PublishDir}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{group}\{#MyAppName}"; Filename: "{app}\{#MyAppExeName}"
Name: "{group}\Uninstall {#MyAppName}"; Filename: "{uninstallexe}"
Name: "{autodesktop}\{#MyAppName}"; Filename: "{app}\{#MyAppExeName}"; Tasks: desktopicon

[Run]
; 1. Silently register Unity Capture DirectShow virtual webcam driver
Filename: "{sys}\regsvr32.exe"; Parameters: "/s ""{app}\drivers\UnityCaptureFilter64.dll"""; StatusMsg: "{cm:RegisterDriverStatus}"; Flags: runhidden waituntilterminated
; 2. Open Private Windows Firewall ports for Wi-Fi MJPEG/API/H.264 + mDNS
Filename: "{sys}\netsh.exe"; Parameters: "advfirewall firewall add rule name=""NosWebcam TCP (28480-28482)"" dir=in action=allow protocol=TCP localport=28480-28482 profile=private"; StatusMsg: "{cm:ConfigureFirewallStatus}"; Flags: runhidden waituntilterminated
Filename: "{sys}\netsh.exe"; Parameters: "advfirewall firewall add rule name=""NosWebcam mDNS (5353)"" dir=in action=allow protocol=UDP localport=5353 profile=private"; StatusMsg: "{cm:ConfigureFirewallStatus}"; Flags: runhidden waituntilterminated
; 3. Optional launch after install
Filename: "{app}\{#MyAppExeName}"; Description: "{cm:LaunchAfterInstall}"; Flags: nowait postinstall skipifsilent

[UninstallRun]
; Cleanly unregister Unity Capture driver and remove Firewall rules
Filename: "{sys}\regsvr32.exe"; Parameters: "/u /s ""{app}\drivers\UnityCaptureFilter64.dll"""; Flags: runhidden waituntilterminated; RunOnceId: "UnregUnityCapture"
Filename: "{sys}\netsh.exe"; Parameters: "advfirewall firewall delete rule name=""NosWebcam TCP (28480-28482)"""; Flags: runhidden waituntilterminated; RunOnceId: "DelFwTcp"
Filename: "{sys}\netsh.exe"; Parameters: "advfirewall firewall delete rule name=""NosWebcam mDNS (5353)"""; Flags: runhidden waituntilterminated; RunOnceId: "DelFwMdns"
