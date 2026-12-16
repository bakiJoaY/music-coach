# 音乐教练

竖屏 Android 应用，包名 `com.musiccoach`。在手机上听自己唱的音高，并对照音名练习。界面为 Jetpack Compose，只锁定竖屏。目标机是小米 12（Android 15）。`minSdk` 31，`compileSdk` / `targetSdk` 35。

开始界面有「开始」和「浏览历史」。「浏览历史」目前只提示功能尚未做好。

## 使用界面

- 中间是音高轨迹，右侧坐标一屏 24 个音。轨迹画实测音高，短促的大跳会留在线上；坐标窗口要等这个音高稳住约 160 毫秒才跟着移动。
- 停留在这个界面期间轨迹一直保留，离开后清空。横向大约 15 秒走完一屏。
- 可以左右拖动回看。监听中松手后，还在唱就约 2 秒回到最右侧；没唱就停在那里，继续唱时回到最右侧。上下拖动用来翻音域。
- 右缘 13 个音名可以点按发声：点一下是短音，按住持续发声。拖动这列会滚动音域。
- 左下角浮动滚动条和右侧音名联动，打开时落在 B2–B3。
- 底部圆形按钮暂停或继续。暂停时停止录音，画面不再自己滚动，仍可上下、左右拖动。继续后接着画，并回到最新位置。
- 录音使用手机自带麦克风。键盘声走媒体播放，可以从有线或蓝牙耳机出来。

`prototype/` 里是界面原型图：`screen-start.png`、`screen-use.png`。

## 构建

需要 JDK 17、Android SDK Platform 35 和 Build-Tools 35.0.1。Gradle 使用仓库里的 Wrapper（8.10.2），不必单独安装。Android Gradle Plugin 8.7.3，Kotlin 2.0.21。

把 `local.properties.example` 复制为 `local.properties`，填上本机 SDK 路径。`gradle.properties` 里的 `org.gradle.java.home` 改成本机 JDK 17；删掉这行时，Gradle 改用环境变量 `JAVA_HOME`。

手机打开 USB 调试并连上电脑。在工程根目录执行：

```text
.\gradlew.bat installDebug
```

这条命令会编译 debug 包并装到当前已连接的设备上。只编译时用 `.\gradlew.bat assembleDebug`，包在 `app\build\outputs\apk\debug\app-debug.apk`。单元测试用 `.\gradlew.bat testDebugUnitTest`。

看运行日志：

```text
adb logcat -s MusicCoach:D MusicCoachMic:D MusicCoachPitch:D MusicCoachTone:D
```
