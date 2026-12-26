# LeafTesters 双端流程测试工具 0.3.0

本机独立运行，JDK 25。不要放入 plugins。保留 dist/lib 和两个 JAR 的相对位置。两端使用独立的协议依赖，Java 26.3 锁定 777，Bedrock 26.71 锁定 2259，连接方式为 NetherNet 内置信令。仅供本机授权测试。

## v0.3 移动、方块和 NPC

移动与交互会改变角色或世界。请使用获准测试的角色和区域。首次执行前先检查示例中的坐标、快捷格和对话选项。以下脚本需要测试角色与名为“守卫”的 NPC 相距不超过三格，且插件提供相应选项。

```yaml
name: 接取守卫任务
client: both
steps:
  - select: 0
  - entities
  - expect_entity: 守卫
  - talk: 守卫
  - expect_dialogue: 欢迎
  - choose: 接取任务
  - expect_dialogue: 已接取
```

| 指令 | 行为 |
|---|---|
| look 90 15 | 设置水平角和俯仰角，单位为度。水平 0 朝南，正俯仰朝下 |
| move 0 2 | 在平地朝指定方向行走，相对位移为 X、Z，单次 0.01 至 32 格 |
| jump / sneak on / sneak off | 原地跳跃或切换潜行。YAML 映射中的 on、off 需加引号 |
| expect_position 0 64 2 0.2 | 等待脚下坐标进入目标半径。可用 state 查看坐标、yaw 和 pitch |
| use_block 1 64 1 up | 朝目标方块上表面使用主手，可触发按钮、箱子等。面可选 down、up、north、south、west、east |
| place_block 1 64 1 up | 先 select 装有方块的快捷格，指向支撑方块及放置面，等待后续断言确认结果 |
| break_block 1 65 1 up 1200 | 对指定方块开始挖掘，1200 毫秒后发送完成请求。时间范围 50 至 15000 毫秒，按工具与硬度设置 |
| expect_block_update 1 65 1 | 等待该坐标的方块更新。可追加本端协议状态 ID，命中后消费该记录 |
| entities / expect_entity 守卫 | 列出或等待 32 格内的实体。按完整名称、type:villager 或 id:42 匹配，编号只在当前会话有效 |
| interact id:42 / talk 守卫 | 朝向并右键三格内唯一匹配的实体。talk 先清空旧消息，避免把旧对白当成新反馈 |
| expect_dialogue 欢迎 | 匹配聊天、标题、副标题、动作栏、菜单标题、基岩表单正文或 NPC 对白的一段文字 |
| choose 接取任务 | 选择唯一同名按钮，清空上一步消息后提交。重复名称可改用旧指令 slot 指定格子 |
| advance | 短按潜行键，适合用潜行推进的剧情。之后用 expect_dialogue 核对下一句 |

**验收边界**

- move 和 jump 依赖平坦、无遮挡的地面，没有自动寻路、地形碰撞或自动绕障。位置包含客户端预测，移动期间收到服务器位置修正会终止当前动作。请用服务器消息、背包变化或菜单等独立信号核对插件效果。
- 方块操作使用绝对坐标，点击面中心须在视点 4.5 格内。只记录服务端发来的方块增量更新，最多保留 4096 个坐标，不解析完整区块。更新也可能是服务器回滚，请核对状态 ID 或物品差值。基岩未收到目标方块更新时使用默认运行时 ID 0，部分服务器可能拒绝。
- 只匹配已下发的实体、名称和文本。显示名若来自独立悬浮字，先用 entities 查找实际交互目标。Java 支持通过消息、潜行和九列菜单对话，基岩另支持简单表单、双按钮弹窗及已关联实体的原生 NPC 对话。不自动执行聊天链接、任意服务器指令或仅靠资源包画面展示的选项。
- examples/movement.txt、examples/block.yml、examples/npc.yml 是可改写的示例。tests/world.yml 供模拟回包测试使用，包含挖掘操作，不要直接用于线上世界。


## 运行与脚本兼容

Windows x64 下载 [免安装版](https://github.com/TuZiz/LeafTesters/releases/download/v0.3.0/LeafTesters-0.3.0-windows-x64.zip)，完整解压，双击 SelfTest.cmd 验证环境。以下命令在解压目录打开 PowerShell 运行。前两条只检查语法，后两条需要将 HOST 和 PORT 替换成获准连接的服务器地址与端口。

    .\JavaTester.cmd lint examples/status.yml examples/orders.txt
    .\BedrockTester.cmd lint examples/item-flow.yml
    .\JavaTester.cmd connect HOST PORT examples/status.yml
    .\BedrockTester.cmd connect HOST PORT examples/status.yml

原有 UTF-8 TXT 脚本可直接运行。YAML 支持 name、client（java、bedrock 或 both）和 steps。每步写一行指令或单键映射。both 表示两端均可运行，两个测试器分别执行。lint 允许检查隔离服专用指令，连接前会按实际地址再次校验。所有动作都用真实测试角色执行，尤其注意 use、drop 和建岛脚本。

下面的例子假设第一个快捷格放着纸质兑换券，插件成功后消耗一张并给出提示。按目标插件改写，先用 inventory 确认各端的实际标识。

```yaml
name: 兑换一张票
client: both
steps:
  - expect_slot: 0 paper
  - save: ticket item:paper
  - select: 0
  - clear_messages
  - use
  - expect_message: any 兑换成功
  - delta: ticket == -1
```

| 指令 | 行为 |
|---|---|
| state / inventory | 输出当前指标或已同步的背包格和物品。未知数据不算零 |
| assert health > 0 | 等待数值达到条件。支持 health、food、saturation、level、xp（当前等级进度）、x、y、z、held、free |
| expect_item stone >= 3 | 汇总 36 格，支持命名空间、原版简写或 name:显示名（无空格），不含装备、副手和光标 |
| expect_slot 0 empty | 等待指定格为空，或用物品 ID 替换 empty |
| save start item:stone / delta start == -1 | 记录基线并比较当前值减基线的差值。也可保存 health 等指标 |
| clear_messages / expect_message title 成功 | 清空消息或按子串匹配，频道有 chat、title、subtitle、actionbar、bossbar、score、any |
| select 0 / use | 选择快捷格或请求向空气使用主手物品。后续用消息、菜单或数量变化确认效果 |
| swap 10 1 | 交换第 10 号背包格和第 1 号快捷格。源格须有物品，两格内容须可区分 |
| drop | 从已选快捷格丢出一个物品。与 swap 一样等待背包更新 |
| timeout 5000 | 此后每个断言的超时毫秒数，默认 15000，范围 1 到 120000 |

- 比较符支持 ==、!=、>=、<=、>、<。数字按协议原值比较。基岩 Y 按站立视角减 1.62 估算，姿态变化有误差。held 包含本地选择。不同版本的物品 ID、翻译和消息分段可能不同。
- 背包格从 0 起，0–8 为快捷栏，9–35 为主背包。关掉容器后再操作。服务器未同步、拒绝或延迟回包时可能超时，重试前先检查物品。只支持快捷切换、主手使用、与快捷格交换和单个丢弃，未实现合成和自动装备。
- 保留最近 256 条非空消息，匹配成功会消费该条，操作前用 clear_messages 隔离旧事件。score、bossbar 监听更新包，不重建完整画面。报告记录步骤和断言结果，不主动转储全部聊天。
- TXT 报告的 STEP 对应原文件行号，YAML 对应步骤序号。脚本失败会中止并以非零状态退出。脚本与报告勿写入敏感信息。
- 开发环境使用 JDK 25，先运行 ./build.ps1，再运行 ./tests/offline.ps1。后者使用模拟回包验证 YAML 兑换、TXT 换格与丢弃、拒绝回执、语法失败及世界交互与对话，不登录服务器。

## 直接使用 JAR

在本目录打开 PowerShell。以下两条命令只在内存中执行测试，不启动游戏、不联网。输出中同名、未解锁是预设用例，末行 PASS offline 表示通过。SLF4J 无日志提供器提示不影响退出码。

    java -jar dist/JavaTester.jar selftest
    java --enable-native-access=ALL-UNNAMED -jar dist/BedrockTester.jar selftest

## 连接

先使用已准备好的隔离服务器及专用测试角色。下面的端口来自本机配置示例，脚本不负责启动服务器。脚本中的点击会发往真实服务器，角色可能触发正常登录与玩法事件。仅运行看过内容的脚本。

    java -jar dist/JavaTester.jar local 25975 examples/java-market.txt
    java --enable-native-access=ALL-UNNAMED -jar dist/BedrockTester.jar connect 127.0.0.1 25976 examples/bedrock-qa.txt

Java local 仅连接本机离线模式，默认测试角色 LeafUITest。Java 正版服务器可用 connect 主机 端口。基岩 connect 填信令端口。直接运行 JAR 的 connect 默认单次授权，登录信息不写入报告。专用基岩脚本默认使用下述本机缓存。仅核对本人发起的请求。不要把验证码发给他人。不会读取现有游戏登录信息，也不自动处理 AuthMe、注册或任何额外验证。若测试服有额外登录关卡，角色可能停在那里。不要为测试停用正式服验证。

省略脚本文件进入交互模式。操作输出只代表已发送，换页成功需要后续 expect 或 button 验证。脚本按行执行。每条断言默认等待约 15 秒。连接后在当前工作目录写入工具名加时间戳的 JSON 记录，包含界面标题、按钮文字和步骤，请按本地游戏数据保管。非零退出码表示出现错误。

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
- examples/bedrock-shop.txt 和 bedrock-market-empty.txt 针对 BedrockUI 的按钮表单。后者适用于无在售商品的市场，有货时入口可能收在功能页。基岩支持简单表单选择、取消、普通箱子有名称的物品点击。双按钮弹窗可以选择或取消，输入表单目前仅支持取消。基岩分块包在内存核对 SHA256，不执行资源内容。
- examples/orders.txt 两端共用。岛屿进度由测试角色决定。
- 工具没有画面，不能检查像素、贴图、模型或实际渲染。未实现自主寻路。不会自动遍历所有按钮。请先审阅脚本内容。自定义点击会产生真实游戏效果，请勿对生产角色盲点。
- v0.1 曾验证本机隔离服 Java 离线登录、基岩微软登录、两端商店与市场跳转，以及基岩资源包哈希。订单仅测到资格拦截，未连接正式服。遇到错误请保留退出码和脱敏后的步骤记录。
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
