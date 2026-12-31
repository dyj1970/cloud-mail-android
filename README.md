# Cloud Mail 邮箱（安卓客户端）

**这是给自建 Cloud Mail 多用户邮箱用户使用的安卓客户端。**

你需要先自己部署好一个 Cloud Mail 服务器（多用户域名邮箱），
然后下载这个 App，填你自己的服务器地址、邮箱账号和密码登录使用。
它不是 Gmail / Outlook 客户端，不能登录谷歌邮箱或微软邮箱，
也不能直接给你一个邮箱账号——邮箱账号在你自己的 Cloud Mail 服务器上。

## 下载

到 [Releases](https://github.com/dyj1970/cloud-mail-android/releases)
下载最新版 APK 安装。安装时手机提示「不允许安装未知应用」的话，
允许这一次即可（自制 App 都会有这个提示）。

## 怎么用

1. 打开 App，先看到「选择账号」页面。
2. 点「＋ 添加新账号」，填：
   - 服务器地址：你自己的 Cloud Mail 地址，比如 `mail.example.com`
     （不用写 `https://`，App 会自动补；也可以写完整地址）
   - 邮箱账号：比如 `name@example.com`
   - 密码：这个邮箱账号的密码
3. 登录成功后进入收件箱。下次打开 App，在选择账号页面点你的账号就能进。
4. 可以添加多个账号，也可以是不同服务器上的账号，点顶部账号行切换。
   同一个邮箱名在不同服务器上算两个账号。
5. 「注册新账号」是在你自己的服务器上注册。能不能注册、要不要注册码，
   取决于你服务器的设置：服务器关闭注册时 App 会明确提示，
   这时请联系服务器管理员开账号，或用已有账号登录。

## 功能

- 多账号、多服务器：添加、切换、移除账号（移除只删手机上的记录，不删邮箱）
- 收件箱 / 已发送 / 回收站，刷新、加载更多、搜索
- 每封邮件左边可勾选，批量删除 / 恢复 / 彻底删除（有确认框）
- 读信：HTML 正文、纯文本兜底、验证码单独大字显示、打开自动标已读
- 回复、写信发送（多收件人逗号分隔）
- 英文邮件点「翻译成中文」翻译主题和正文，可切回原文
- 字体偏大加粗，按钮大，方便看
- 自动更新：打开 App 时自动检查 GitHub 上有没有新版，
  有新版会弹出提示和更新说明，点「立即更新」下载安装；
  也可以在选择账号页面点「检查更新」手动检查

## 自动更新说明

- 新版发布在 GitHub Releases，App 打开时自动检查（检查失败不打扰你）。
- 点「立即更新」后 App 下载新版 APK 并校验大小（有校验值时也校验 SHA-256），
  然后弹出安卓安装界面。**安卓规定安装时必须你自己点一下「安装」确认**，
  不能完全静默安装。
- 第一次用自动更新时，安卓可能要求你允许这个 App 安装更新，
  按提示允许一次即可。
- 更新是覆盖安装，账号保持登录，不用重新输密码。
- 如果连不上 GitHub（比如网络需要代理），开代理/VPN 后再点「检查更新」，
  或到 Releases 页面手动下载。

## 隐私

- 密码和登录令牌只用 Android Keystore 加密存在你手机本地，
  只发给你填的那个 Cloud Mail 服务器登录，不发给别人。
- 翻译功能只有你点「翻译成中文」时，才把这封邮件的文字发给翻译服务
  （Google Translate，失败时备用 MyMemory）；不点不发。
- 检查更新只访问 GitHub 看版本号，不带你的邮箱账号和邮件内容。

## 限制

- 暂时不能下载附件（会列出附件名和大小，下载请用网页版），写信也不能带附件。
- 没有新邮件推送通知，打开 App 点刷新看新信。
- 服务器如果开了登录/注册验证码（Turnstile），App 可能登录或注册不了，
  请先用网页版，或在服务器设置里关掉验证码。

## 从源码构建

需要 JDK 17 和 Android SDK（platform 34、build-tools 34.0.0），不用 Gradle。
仓库里不含任何签名钥匙和密码，你需要自己的签名钥匙：

```bash
keytool -genkeypair -keystore my.keystore -alias mykey \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -dname "CN=Cloud Mail Android, O=Personal, C=CN"
export JAVA_HOME=/path/to/jdk17
export ANDROID_SDK_ROOT=/path/to/android-sdk
export KEYSTORE_PATH=$PWD/my.keystore
export KEYSTORE_PASSWORD=你的钥匙密码
export KEY_ALIAS=mykey
./build.sh
```

注意：自己签名的 APK 和 Releases 里的 APK 签名不同，
不能互相覆盖安装，需要先卸载再装，账号要重新登录。
