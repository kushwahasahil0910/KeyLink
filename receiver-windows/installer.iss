; Optional installer (Inno Setup 6): run build.ps1, then "iscc installer.iss".
[Setup]
AppName=KeyLink Receiver
AppVersion=1.0.0
DefaultDirName={autopf}\KeyLink
DefaultGroupName=KeyLink
OutputBaseFilename=KeyLinkReceiverSetup
PrivilegesRequired=admin
CloseApplications=yes

[Files]
Source: "dist\KeyLinkReceiver.exe"; DestDir: "{app}"

[Icons]
Name: "{group}\KeyLink Receiver"; Filename: "{app}\KeyLinkReceiver.exe"

[Run]
Filename: "netsh"; Parameters: "advfirewall firewall add rule name=""KeyLink Receiver"" dir=in action=allow program=""{app}\KeyLinkReceiver.exe"" enable=yes profile=private"; Flags: runhidden
Filename: "{app}\KeyLinkReceiver.exe"; Description: "Start KeyLink Receiver"; Flags: nowait postinstall skipifsilent runasoriginaluser

[UninstallRun]
Filename: "taskkill"; Parameters: "/f /im KeyLinkReceiver.exe"; Flags: runhidden; RunOnceId: "stop"
Filename: "netsh"; Parameters: "advfirewall firewall delete rule name=""KeyLink Receiver"""; Flags: runhidden; RunOnceId: "firewall"
