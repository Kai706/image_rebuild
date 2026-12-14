# 取景

AI 帮你重新构图的 Android 相册工具：选一批照片，每张照片 AI 给出两三个裁剪方案，你挑一个，再批量存回相册。

怎么裁、裁成什么长宽比，都由 AI 决定；你只做最后的选择。

## 怎么用

1. 第一次打开，到「设置」里填 Claude API 密钥。
2. 点「选择照片」，一次可以选多张（最多 50 张）。
3. 每张照片会先在手机上拉直，再缩小后发给 Claude。Claude 返回几个裁剪方案，每个都有名字和理由。
4. 默认选中 Claude 最推荐的那个。不同意就点别的方案；都不满意可以「换一组方案」，或者选「都不要」跳过这张。
5. 点「导出」，选中的方案按原图分辨率存到相册「取景」，不改动原图。

没填密钥、或者某张照片请求失败时，可以改用手机上的本地算法出方案。本地算法只会找「显眼的一块」，不理解画面内容，效果不如 Claude。

## 隐私与费用

- 填了密钥后，每张照片会缩小到大约 100 万像素以内发给 Claude。不填就不会有任何照片离开手机。
- 密钥只存在手机本机，不在代码里，也不会被提交到这个仓库。
- Claude 按用量计费，费用记在你自己的密钥账户上。一张图加上回复大约是几千个 token，具体价格见 Anthropic 的定价页。
- App 不申请相册权限：选照片用系统照片选择器，存照片只写自己新建的文件。

## 自动更新

装的是 Releases 里的正式版时，App 每次打开会查一下这个仓库的最新 Release（6 小时内查过就跳过），有新版就自动下载并交给系统安装。

- 第一次更新，系统会要求允许「安装未知应用」，并让你确认一次。
- Android 12 及以上，之后的更新按系统规则可以不再弹确认；是否真的免确认取决于手机厂商的系统，没法保证。
- 更新要求新旧两个安装包用同一个密钥签名，所以只有 Releases 里的正式版之间能互相更新。本机编译的调试版（版本号以 `-dev` 结尾）不参与自动更新。
- 这个仓库必须是公开的，App 才能不带登录信息地查到 Release。

### 发布一个新版本

```
git tag v0.2.0
git push origin v0.2.0
```

推送标签后，`.github/workflows/release.yml` 会跑测试、用固定密钥打包，并创建 Release。版本号取自标签。

### 第一次发布前：准备签名密钥

只需要做一次。密钥文件自己保管好，丢了就没法再给已安装的 App 发更新。

```
keytool -genkeypair -v -keystore ~/qujing-release.jks -alias qujing -keyalg RSA -keysize 2048 -validity 10000
```

然后在仓库的 Settings → Secrets and variables → Actions 里加四个 secret：

| 名字 | 内容 |
| --- | --- |
| `KEYSTORE_BASE64` | `base64 -i ~/qujing-release.jks` 的输出 |
| `KEYSTORE_PASSWORD` | 生成密钥时设的密钥库密码 |
| `KEY_ALIAS` | `qujing` |
| `KEY_PASSWORD` | 密钥密码（生成时没单独设的话，和密钥库密码相同） |

## 工程结构

```
engine/   纯 Kotlin，不依赖 Android
          Tilt.kt       测画面倾斜角，用来拉直
          Proposals.kt  Claude 返回坐标的换算和检查、按 Claude 的规则缩图、本地替补方案、版本号比较
          Saliency.kt   本地的主体识别（替补方案用）
          Crop.kt       本地的裁剪框打分（替补方案用）
app/      Android App（Jetpack Compose）
          data/ClaudeClient.kt   调 Claude 的 Messages API
          data/Updater.kt        查 Release、下载、安装
          data/PhotoViewModel.kt 流程和状态
          ui/                    界面
```

## 构建

需要 Android Studio，或者命令行下的 JDK 17 加 Android SDK（API 36）。

```
./gradlew :engine:test          # 引擎的单元测试
./gradlew :app:assembleDebug    # 本机调试版，产物在 app/build/outputs/apk/debug/
```

## 关于坐标的准确性

Claude 返回的是它看到的那张图上的像素坐标。Claude 收到图片后会按固定规则缩小，所以 App 在发送前先按同样的规则把图缩好，这样坐标可以直接换算回原图。视觉模型给的坐标仍可能有几个像素到百分之几的偏差，裁剪框贴得不够准时，可以换一个方案或换一组。
