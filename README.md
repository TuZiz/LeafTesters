# Leaf 双端菜单测试工具 0.1

本机独立运行，JDK 25。不要放入 plugins。保留 dist/lib 和两个 JAR 的相对位置。两端使用独立的协议依赖，Java 26.3 锁定 777，Bedrock 26.71 锁定 2259，连接方式为 NetherNet 内置信令。仅供本机授权测试。

## 从这里开始

在本目录打开 PowerShell。以下两条命令只在内存中执行测试，不启动游戏、不联网。输出中同名、未解锁是预设用例，末行 PASS offline 表示通过。SLF4J 无日志提供器提示不影响退出码。

    java -jar dist/JavaTester.jar selftest
    java --enable-native-access=ALL-UNNAMED -jar dist/BedrockTester.jar selftest

## 连接

先使用已准备好的隔离服务器及专用测试角色。下面的端口来自本机配置示例，脚本不负责启动服务器。脚本中的点击会发往真实服务器，角色可能触发正常登录与玩法事件。仅运行看过内容的脚本。

    java -jar dist/JavaTester.jar local 25975 examples/java-market.txt
    java --enable-native-access=ALL-UNNAMED -jar dist/BedrockTester.jar connect 127.0.0.1 25976 examples/bedrock-qa.txt

Java local 仅连接本机离线模式，默认测试角色 LeafUITest。Java 正版服务器可用 connect 主机 端口。基岩 connect 填信令端口。直接运行 JAR 的 connect 默认单次授权，登录信息不写入报告。专用基岩脚本默认使用下述本机缓存。仅核对本人发起的请求。不要把验证码发给他人。不会读取现有游戏登录信息，也不自动处理 AuthMe、注册或任何额外验证。若测试服有额外登录关卡，角色可能停在那里。不要为测试停用正式服验证。

省略脚本文件进入交互模式。操作输出只代表已发送，换页成功需要后续 expect 或 button 验证。脚本按行执行。每条断言最多等待约 15 秒。连接后在当前工作目录写入工具名加时间戳的 JSON 记录，包含界面标题、按钮文字和步骤，请按本地游戏数据保管。非零退出码表示出现错误。

| 指令 | 含义 |
|---|---|
| open servermenu | 打开主菜单，其他允许的入口为 orders、market、ymshop open main、starorder bounty normal |
| expect 材料商店 | 等待标题包含指定文字 |
| button 返回商店 | 等待出现指定按钮 |
| click 返回商店 | 按完整名称点击唯一按钮 |
| slot 3 材料商店 | 按从 0 开始的序号和完整名称同时核对，适合多个格子共用同一按钮 |
| orderResult | 检查订单页或未解锁提示。LOCKED 仅说明触发资格提示，不能证明订单操作可用 |
| list | 列出当前窗口 |
| back | 关闭容器或取消表单。返回上级请点击对应的返回按钮 |
| wait 800 | 等待 800 毫秒 |
| quit | 退出交互模式 |

## 脚本和边界

- examples/java-market.txt 和 java-shop.txt 按本地 StarMarket、Ymshop 菜单定义编写。Java 只处理普通九列菜单上半区有名称的物品，按左键提交。Java 不渲染资源包，收到请求会拒绝，强制包服务器可能断开。
- examples/bedrock-shop.txt 和 bedrock-market-empty.txt 针对 BedrockUI 的按钮表单。后者适用于无在售商品的市场，有货时入口可能收在功能页。基岩支持简单表单选择、取消、普通箱子有名称的物品点击。输入表单与双按钮弹窗目前仅支持取消。基岩分块包在内存核对 SHA256，不执行资源内容。
- examples/orders.txt 两端共用。岛屿进度由测试角色决定。
- 工具没有画面，不能检查像素、贴图、模型或实际渲染。当前版本聚焦菜单，未实现自主寻路、挖掘、放置或 NPC 操作。不会自动遍历所有按钮。示例不执行最终购买、上架、交货或领取。自定义点击会产生真实游戏效果，请勿对生产角色盲点。
- 已验证本机隔离服 Java 离线登录、基岩微软登录、两端商店与市场跳转，以及基岩资源包哈希。订单仅测到资格拦截，未连接正式服。遇到错误请保留退出码和脱敏后的步骤记录。
- 重新构建使用 ./build.ps1，依赖本机 Leaf libraries 与已固定的 dist/lib 协议包。Java 与基岩的 Geyser 库不能互换。


## 本机隔离服复测

在项目目录运行，确认隔离服已启动。Java 可依次运行 examples/java-shop.txt、examples/java-market.txt 和 examples/orders.txt。基岩可在本人 PowerShell 执行 .\bedrock-qa.cmd。仅 127.0.0.1:25976 使用 qa-server/qa-public.der 中的隔离服公钥固定验证。更换隔离服身份后需要由管理员更新对应公钥。禁止分享或分发 qa-server 目录。

examples/java-qa-home.txt 会在本机 25975 的测试世界创建空岛，只用于无岛测试角色。Java local 模式可加 JVM 参数 -Dqa.newIsland=true 选择专用角色 LeafUIBuild。已经建岛时直接运行 orders.txt。订单的 LOCKED 分为未入岛或权限不足、入驻条件不足、供货资格不足。查看报告中的具体状态。


## 基岩测试账号

以下命令在本机项目目录的交互式 PowerShell 中运行，只连接固定公钥的隔离服。

| 命令 | 行为 |
| --- | --- |
| .\bedrock-qa.cmd | 第一次由本人授权并保存，以后优先加载并由 MinecraftAuth 按需刷新 |
| .\bedrock-qa.cmd verify | 首轮脚本通过后等待 4 秒，启动新进程只用缓存运行同一套测试。第二份报告检查 AUTH local cache、LOGIN_SUCCESS、PLAYER_SPAWN、PASS script |
| .\bedrock-qa.cmd once | 不读取也不更新缓存，仅本次登录 |
| .\bedrock-qa.cmd renew | 重新授权，取得新的游戏登录凭据后更换本机缓存 |

缓存只用于这个测试器。位置为 %LOCALAPPDATA%\LeafTesters\Bedrock\qa-v1.dpapi。使用 Windows DPAPI 当前用户范围加密。共用 Windows 账号的程序仍可能访问，请使用专用测试账号。在共享设备上选 once。禁止分享此文件。需要停止记住账号时，关闭测试器后仅移除此文件。此操作不会撤销微软端授权。网络失败先检查网络，授权失效或缓存损坏时使用 renew。出现 WARN CACHE write failed 时本次登录可继续，但下次可能需要再次授权。
