# Install VNPatcher

Download the file for your device from the [releases](https://github.com/martin-t-t/vn-patch-radar/releases).

| Device | File |
|---|---|
| Steam Deck, Linux PC | `VNPatcher-<version>-x86_64.AppImage` |
| Ayn Thor, other Android 8+ devices | `VNPatcher-<version>-android.apk` |
| Windows PC | `VNPatcher-<version>-windows.msi` |

## Steam Deck

1. Hold the power button and choose **Switch to Desktop**.
2. Download the AppImage, and move it to a folder where it can stay, such as `Applications` in your home folder.
3. Right-click the file, choose **Properties**, then **Permissions**, and allow it to be executed.
4. Double-click it to check that it starts.
5. In Steam, choose **Games**, then **Add a Non-Steam Game to My Library**. Choose **Browse** and select the AppImage.
6. Return to Gaming Mode. The app is in your library under **Non-Steam**.

The app uses the D-pad, A and B. If they do nothing, open the controller settings of the app in Steam and choose a
template that sends keyboard keys: arrows for the D-pad, Enter for A and Escape for B.

**Update:** choose **Update** when the app says that there is a new version. It replaces the file, keeps its name and starts
again. Your settings and matches are kept.

**Remove:** delete the file, and the folder `~/.local/share/vn-patch-radar` with your settings and matches.

## Ayn Thor

1. Download the APK on the Thor and open it.
2. Android asks to allow installing apps from this source. Allow it, then go back and install.
3. Start the app on the upper screen. It explains how to connect GameNative.

For games on the internal storage, only programs inside GameNative can change the files. The app puts the patch and a
script in the folder `VN Patches` of your downloads. You start `install.bat` there with **Open container** in GameNative,
and the app notices when it is done. `undo.bat` puts the original files back, so keep that folder. This needs “Allow access”
in this app, and the edition of GameNative from its GitHub page. It has not been tested on a Thor yet.

Without that script, the game has to be on an SD card or USB drive: in GameNative's settings, turn on “Write to external
storage” before you install the game there. Then open the game in this app and choose “Allow access”. Android 11 or newer
is needed, and the edition of GameNative from its GitHub page.

The lower screen shows the patches of the game that is selected on the upper one. You can install and undo them there too. Move through the library with the
D-pad, or touch a game. The controller always works on the upper screen: press A to open the patches there too. To keep
the lower screen for something else, turn off **Use both screens** in the settings.

**Update:** choose **Update** when the app says that there is a new version. The first time, Android asks you
to allow this app to install updates. It may also ask you to confirm an update. The app closes, and you open it again. Your settings and
matches are kept.

If Android refuses because of a conflict with an existing package, you have a test build. It never offers updates.
Undo its patches, then uninstall it first. This removes its settings and matches.

## Windows

1. Open the MSI file.
2. Windows may show **Windows protected your PC**, because the installer has no paid certificate. Choose **More info**,
   then **Run anyway**. To check the file first, see below.
3. The app is in the Start menu. It is installed for your account only, without administrator rights.

**Update:** choose **Update** when the app says that there is a new version. It closes, installs it in the same folder and
starts again. Your settings and matches are kept.

**Remove:** uninstall it in the Windows settings. Your settings and matches stay in `%LOCALAPPDATA%\vn-patch-radar`, which
you can then delete.

## Check a download

Each release has a `SHA256SUMS.txt`. Compare its line for your file with the result of:

```sh
sha256sum <file>     # Linux
```

```powershell
Get-FileHash <file>  # Windows
```
