# 重建 DSH Mobile APK（给智能体）

软件自身源码在 `files/dsh-home/selfdev/app-src/`（AndroidManifest.xml、src/、build-app.sh、libs-java/）。
构建资产（引擎 zip、模板 dshhome.zip、原生库 libs）放在共享存储 `/sdcard/Download/dshtop-build/`：
`engine.zip`、`dshhome.zip`、`libs/`（libdshnode.so libnode.so libdsh_flock.so libdsh_pty.so librg.so libc++_shared.so）。

## 工具链
Termux（`/data/data/com.termux/files/usr/bin`：aapt2、javac、d8、apksigner、java、jar、keytool、unzip、bash）。
通过 device MCP 的 `termux_run` 或 `shizuku_shell` 以 `run-as com.termux` 身份运行。

## 步骤
1. 把源码与资产送进 Termux 私有目录（设备内管道，不经过网络）：
   - 在共享存储打包源码：`tar -czf /sdcard/Download/dshtop-build/proj.tgz -C <app-src> AndroidManifest.xml src build-app.sh libs-java`
   - `run-as com.termux sh -c 'rm -rf /data/data/com.termux/files/home/dshtop-build; mkdir -p .../proj/assets .../proj/libs'`
   - `cat /sdcard/Download/dshtop-build/proj.tgz | run-as com.termux sh -c 'cat > .../proj.tgz'` 后 `tar -xzf` 解包到 `.../proj`
   - 同理传入 `engine.zip`、`dshhome.zip` 到 `.../proj/assets/`，`libs/` 6 个 .so 到 `.../proj/libs/`（或传 libs.tgz 解包）。
2. 在 Termux 内后台构建（约 30 秒；不要直接前台执行否则工具超时）：
   `nohup /data/data/com.termux/files/usr/bin/bash .../proj/build-app.sh .../proj > .../build.log 2>&1 &`
   轮询 `tail .../build.log`，出现 `== OK: build/app-signed.apk` 即成功。
3. 把产物传回共享存储：
   `run-as com.termux cat .../proj/build/app-signed.apk | cat > /sdcard/Download/apkbuild/DSH-Mobile-1.0.0.apk`
4. 安装（同签名覆盖，保留 App 数据）：
   `shizuku_shell` 执行 `pm install -r /sdcard/Download/apkbuild/DSH-Mobile-1.0.0.apk`
   安装会杀掉正在运行的旧进程，新 App 下次启动加载新版本；用 `shizuku_shell` 的 `am start -n dev.dsh.mobile/.MainActivity` 可重新打开（注意会占用户屏幕；最好留给用户）。

## 修改代码
改 `selfdev/app-src/src/dev/dsh/mobile/*.java`、`AndroidManifest.xml`、`build-app.sh` 后按上述流程重建。改模板/技能/文档则改 `selfdev/` 内文件并同步到 `files/dsh-home/`（运行时不经过 APK 模板即可生效的文件）。
