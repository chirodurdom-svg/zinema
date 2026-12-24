' Runs Porda without a window. Windows starts this at sign-in (scheduled task "Porda").
Set sh = CreateObject("WScript.Shell")
here = CreateObject("Scripting.FileSystemObject").GetParentFolderName(WScript.ScriptFullName)
sh.CurrentDirectory = here
code = sh.Run("cmd /c (if exist data\paths.cmd call data\paths.cmd) & node server.mjs > data\server.log 2>&1", 0, True)
WScript.Quit code
