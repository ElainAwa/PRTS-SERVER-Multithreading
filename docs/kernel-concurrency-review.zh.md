# PRTS 并发内核审查与修复路线

本次合并基线为 `base/new-kernel` 的 `95ada4570932259e2f0b8a2a74ccedf8356e409b`。前十一轮审查始于 `ae2c836e74484b736e37ff78b60c57b9afe8d3fb`，目标环境为 Java 21、Minecraft 1.21.1 和 NeoForge 21.1.268。审查按入口、共享状态、等待关系与异常出口追踪。清点覆盖 12 份 Mixin 配置。两次基线的 prts 目录分别有 1214 和 1222 个 Java 文件，其中 kernel 目录均为 496 个。以下结论限于列出的路径和试验，文件计数只表示检索范围。

## 从服务端入口到提交

| 层次 | 入口与职责 | 审查要点 |
| --- | --- | --- |
| 构建及加载 | settings.gradle 纳入 installer、i18n-config、common、NeoForge、Fabric、bootstrap。buildSrc 生成 Spigot 并重映射。common 中 PrtsMixinPlugin 与平台插件按配置选择注入 | 同一目标可能由不同清单声明，必须结合插件过滤、优先级和实际导出字节码判断。保留默认开关与平台隔离 |
| 帧和维度 | KernelModule.beginTickEarly / beginTick 建立 tick 上下文，TickPlanStore 按序列发布，SharedRuntime 管理线程池和 arena。MultiWorldTickRuntime 依据监听器与世界资格决定并发或串行 | 世界卸载、重载和未完成工作交叉时须保留旧代资源，主线程需继续服务读请求 |
| 派发 | WorkerPool 的 fast 路径使用本地双端队列、公共 inbox 和窃取，随后轮询高优先级、通用和按世界分片的队列。CooperativeWait 在等待中泵送宿主或 worker 需求 | 饱和、嵌套、异常、取消均须有终态。不能让同池所有线程等待队尾的空壳任务 |
| 实体和方块实体 | EntityDeclarationIntake、NativeEntityPump、ServerThreadOwnerPhase 做分片与所有权处理。RegionTickDagRuntime 把实体、宿主及原版 BE 门与 ModTopologyWaveRuntime 的岛依赖接起来 | 跟踪按区开门、缓存失效时取消、已执行动作去重和收敛。主线程不可随意代跑带权限的模组体 |
| 区块与 tick | TickParallelRuntime、TickRandomBatchRuntime 和大岛分片走 FlatDagScheduler。先着色，再按颜色定向并生成 CSR。NaturalSpawnerParallelRuntime 另用分槽归并 | 保留负坐标、权重、半径、邻接顺序和每个槽唯一写者。独立节点可同时开始，相交写域须有序 |
| 模组和插件 | ModTopologyRuleRegistry 编译规则，ModCircuitBreaker 降级与冷却，AdaptiveFootprintRegistry 记录额外写入，ModLaneCoordinator 协调跨世界互斥键。SimplePluginManagerMixin 依次检查空链、owner 同步许可、插件通道和宿主回退 | 检查配置撤销、单次事件实际监听器、租约恢复、故障后的再次准入。Create、MineColonies 还各有专用注入，通用通道测试不能替代整包实测 |
| 读写与退出 | PrtsChunkDemand、OwnerReadDemand、ChunkPacketShareCache、PlayerRegionParallelRuntime、DispatchReadings、SharedRuntime.close | 区块按代缓存、移动包按连接排序、关闭时隔离仍有写者的 arena。检查等待中断、失败传播与线程存活 |

## 优先级、证据与修复顺序

1. **P0，错误返回后仍有写者。** WorkerPool.parallelFor 和 parallelForIndexed 在 catch 里直接完成异常 future，调用侧也可能直接抛出。用两个 worker 让切片 0 等待闩锁、另一片抛错，基线两个调用都在闩锁打开前结束。实体预处理、刷怪槽、BE 数组可能被提前重用。统一切片控制逻辑，首错封闭未领取区间，只等已领取片退出后重抛。保留嵌套调用方参与及部分接单。CooperativeWait.joinAll 同样须排空其余 future。验证关闭丢弃未启动切片也能终止。
2. **P0，饱和时模组通道递归。** ModLaneCoordinator.releaseAndDrain → dispatchAcquired → inline fallback → releaseAndDrain。单槽已满，持有同一键后排入一万项，释放时基线抛 StackOverflowError。改为迭代排空，始终在锁外执行，保留首次拒绝交还调用方的语义。覆盖多键重排、异常、完成回调、键可再次获取。
3. **P0，队列槽与线程生命周期。** WorkStealingDeque.stealTop 先 CAS 推进 top，再清数组。若窃取者暂停到环绕，可能清掉后来的任务，且 fanout 可以复用同一 Runnable。用每次入队唯一的标识保护清理。WorkerPool.work 在 park 后发现任务残留中断便退出，active 却未减少，单 worker 基线下一任务超时。仅在任务边界消费旧中断，保留关闭与退役检查。排空与发布互斥，检查共享取消令牌由最后一项释放。
4. **P1，DAG 门与关键路径。** buildWithGates 允许门带真实前驱，releaseGate 每次都减入度，重复通知可能提前释放。当前区域门主要是源节点，带入边风险属于通用接口。按每次执行独立记录开门，拒绝非门通知，覆盖重复声明、重复开启、深链取消。避免递归释放深链。
5. **P1，模组降级可见性。** ConcurrentHashMap 仅发布 Entry[]，槽位在放入 map 后才赋值，读取未同步。onServerTick 扫描后写 false 可能覆盖并发的新探测请求。改用原子槽与扫描前领取信号，单项计数继续按 entry 加锁。验证首次并发上报、域隔离与冷却。
6. **P1，插件准入和规则刷新。** ModEventAndPluginRouter 判断和执行两次取 HandlerList，期间注册或启用的新监听器可能落入错误的插件通道。保留一次准入快照，禁用监听器不补入，执行后恢复租约。ModTopologyRuleRegistry 每次刷新把规则再次前插且只增不减插件授权，ClassValue 版本失配后每次解析都重新编译。分离 YAML 和运行时注册，完整解析后替换配置，按版本更新缓存。保留永久 L0 安全钉和手工注册。测删除、重复加载和失败保留。
7. **P2，构图成本。** FlatDagScheduler 对同一组邻居做着色、度数统计和填边三次查表，两种排序还会装箱。改为原始类型排序，在着色时用已着色邻居累计度数，再按原顺序填边。比较随机图与朴素冲突矩阵，检查根顺序、边和拓扑可达性。4096 节点，固定种子 836，预热 40 次，采样 61 次，比较构图时间和当前线程分配量。不得据此推断全服 TPS。

## 后续实服验证和有条件优化

- 负载矩阵覆盖全部关闭、仅实体、BE 加模组、随机与计划 tick、多维度共同开启。固定存档副本、玩家脚本和视距，比较 MSPT p50/p95/p99、各队列等待、宿主回退、区块读取、GC 和每 tick 已处理量。小图、密集热点、跨区机械网络分别记录。先确认输出一致再考虑调整 48 片、24 worker 上限和唤醒数。
- fast 队列持续非空时可能挤压普通队列。先记录最老任务年龄和读请求等待，验证是否需要按预算让行。强行轮转可能让依赖当前阶段的任务重入。检查原始 submitFast 调用的 shutdown 语义，逐域验证取消时资源归还。
- Create 的 TorquePropagator 在 common 和 NeoForge 清单均出现。检查实际选中 mixin、世界载入与卸载、同网络并行创建和断连。MineColonies 验证跨区居民与中心数据，插件验证监听器注册变动、回退恰好一次。检查玩家移动后立刻传送、断线和跨维度卸载。未获得真实模组和运行证据前，保留专用兼容钩子。
- 使用仓库 tools/mixin-dynamic-test 核对注入命中和行为。按功能提交，发现回归可逆序回退相关提交。紧急处置先关闭受影响的并行开关，停服后切换已验证构件并使用备份副本验证。

## 第二轮审查补充，写入实现前

- **P0，部分拒绝导致提前读取。** PrtsChunkDurableSaveMixin 的 IO 回退和 PrtsExplosionFastMixin 的可见性预计算都在拒绝时 countDown 一次，随后又按 workers - launched 扣除全部未提交项。两项中只接收第一项时，调用方可立即越过闩锁，丢掉尚在编码的 NBT 或把未算出的默认零值作为爆炸遮挡率。抽取共用的调用方参与式汇合逻辑，用只接收一次的执行器和阻塞写者测试，退出前恢复中断。
- **P1，刷怪重放粒度。** NaturalSpawnerParallelRuntime 在非主线程用 parallelFor(count, 4) 动态扩大范围，却按固定四块补跑。193 个区块时内部步长为 5，首个范围失败就可能连同相邻范围的成功项一起补跑。两条路径还会重复调用失败点之前已完成的区块。按绝对索引只记录失败点与未访问后缀，保留原有冷区块跳过和提交上限。单个模组调用在抛错前的外部副作用无法由调度层撤销。
- **P1，跨模组分组发布。** ModIdentityResolver 的两次并发并查集重建可能按反序发布，后写者覆盖较新的合并。仅串行化新增边后的重建，保留读取快照和重复边快速路径。已加入并发长链验证。

## 构建与测试工具审查

干净 Gradle 8.13 缓存实际在 :bootstrap:fabricAsyncCatcher 因缺失 mappings-srg.tiny 失败。RenameAsyncCatcherTask 两个平台都读 common 的 SRG 扩展表，但当前 Loom 的 common 只生成含 official、intermediary、named 的 mappings.tiny。NeoForge 需要的已经是 named，直接保留原表。Fabric 显式声明标准 Tiny 文件为任务输入，检查映射后的类、方法描述符和所有原因字符串，禁止用空表跳过异步检查。Windows 上验证工具硬编码冒号类路径、默认相对链接及离线服全网卡监听也影响复现实验，改用平台分隔符、绝对路径、必要时复制和回环绑定。

成品逐项对照又发现 Fabric 表中 ServerLevel.getEntities 仍是 named。Tiny 只在父类 Level 声明映射，实际 intermediary 的 ServerLevel 覆盖方法是 method_31592。仅看构建成功和原因条数会漏掉这一项。为重映射任务显式传入 named 游戏 JAR，按父类查找同签名映射，保持目标类仍是 ServerLevel。对照两端游戏字节码核验全部 Minecraft 方法。保留旧版 Forge 的 NetworkHooks 条目，单独标记为无对应类。

## 构图基准与复现

工具见 [GraphBench.java](../tools/kernel-benchmark/GraphBench.java)。在 Windows 11、Temurin 21.0.13、fastutil 8.5.12 上以 256 MiB 固定堆交替启动两个版本，每对轮换先后，共六对 JVM。先编译 common，再将基线单个 FlatDagScheduler.java 编译到独立目录并置于相同 classpath 首位，只改变被测构图实现。表内时间取各 JVM 的 61 次测量中位数，再对六次结果取中位数。分配量是 ThreadMXBean 的构图线程平均字节数，跨 JVM 也取中位数。每轮预热 40 次。四组初始队列、每个节点边起点和有序目标的校验值逐组一致。随机小图的逐边比较另由 ChunkGraphTest 执行。

| 4096 个区块 | 基线 ms | 修改后 ms | 耗时降低 | 基线 B/图 | 修改后 B/图 |
| --- | ---: | ---: | ---: | ---: | ---: |
| 64×64，统一半径 2 | 2.884 | 1.951 | 32.4% | 564767 | 469301 |
| 64×64，半径 0–2 | 5.892 | 4.275 | 27.4% | 632808 | 537824 |
| X 轴间隔 5，半径 0–2 | 4.633 | 3.230 | 30.3% | 428600 | 333104 |
| 64×64，半径全为 0 | 0.642 | 0.338 | 47.4% | 407328 | 262344 |

以下命令在仓库根目录运行，示例使用 Bash。Windows 的 classpath 使用分号。可多次交换最后两行的运行顺序。计时不含校验、调度、任务、世界读写或 GC 分析。机器负载、JIT 和图形状都会影响结果，无法据此换算整服吞吐量。

```bash
./gradlew :arclight-common:classes
tmp=$(mktemp -d)
fastutil=$(find "${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1/it.unimi.dsi/fastutil/8.5.12" -name fastutil-8.5.12.jar -print -quit)
cp="arclight-common/build/classes/java/main:$fastutil"
git show ae2c836e:arclight-common/src/main/java/io/izzel/arclight/common/prts/kernel/dispatch/FlatDagScheduler.java > "$tmp/FlatDagScheduler.java"
javac -encoding UTF-8 -cp "$cp" -d "$tmp/base" "$tmp/FlatDagScheduler.java"
javac -encoding UTF-8 -cp "$cp" -d "$tmp/tool" tools/kernel-benchmark/GraphBench.java
java -Xms256m -Xmx256m -cp "$tmp/base:$tmp/tool:$cp" GraphBench
java -Xms256m -Xmx256m -cp "$tmp/tool:$cp" GraphBench
```

## 第三轮审查，饱和回退与异常退出

- **P0，宿主补跑丢失进程互斥。** ModLaneCoordinator 对首次提交失败的任务先释放所有键再返回 false。RegionTickDagRuntime 和 ModTopologyWaveRuntime 将真实动作移到另一个队列，宿主取出时未重新检查键。另一维度可在此期间取得同一键。补跑抛错还会越过 releaseBody，或在缓存不匹配时遗漏已执行标记。用单槽池制造拒绝，在补跑前占用第二个键，检查不能部分持有或穿透。保留原 DAG 节点和作用域，宿主以非阻塞方式重新原子取得全部键，冲突时让出并继续泵送，取消只结束节点。单个带锁岛也走同一拒绝路径。
- **P0，异常导致未完成即退出。** RegionTickDagRuntime.finishRemainingOnHost 在宿主重叠工作抛错时已置 consumed，后续无法再排空。调度器在门谓词或提交回调抛错时可能丢掉节点，取消遗漏一个门也会无限等待。先记录首错，关闭未开始节点，继续收敛已发工作再返回异常。验证无参数取消、迟到的开门、回调故障与仍在运行的同伴。同步 execute 没有外部开门句柄，须拒绝带门的图。
- **P1，验证结果的来源可能混淆。** 在 Spigot 生成期间推进纯文档提交，实测保留包出现文件名和短哈希指向旧提交、完整哈希和时间指向新提交。使构建在版本不一致时明确失败，最终验证保持工作树干净且整个构建期间不切换版本。超平坦测试世界未给地层时服务端报告 No key layers，显式提供原版默认四层。

- **P1，安全点筛选和异步状态不一致。** ModTopologyWaveRuntime 无锁队列中 worker 会跳过 activeMask 屏蔽项，宿主偷取队尾没有同一检查。派发前依据掩码压紧可执行下标，使两端共享同一集合并处理全屏蔽。ActiveWave.isDone 跟踪 DAG，future 却返回另一份永不完成或启动时已完成的信号。由同一个图在完成钩子结束后发布状态和异常，按需创建通知对象。检查关闭、正常完成和失败。此信号表示节点收敛，作用域刷新仍需 awaitAndFinishOnHost。

## 第四轮审查，领域调度的重复实现

- **P0，玩家与随机 tick 重复实现批次协议。** PlayerRegionParallelRuntime 先执行 hostOverlapWork 再等待，宿主抛错时遗漏等待，非宿主在提交成功时可能完全略过重叠动作。TickRandomBatchRuntime 采样首错直接结束 samplingDone，仍有其他采样器访问同一个世界，且多世界 worker 默认不帮助自身的采样任务。NaturalSpawnerParallelRuntime 的主线程路径另有一份无法感知关池丢弃的计数器。为需要固定步长及异步重叠的调用方复用 WorkerPool 区间执行器，保留每个领域的粒度、并发度、宿主偷取开关和刷新顺序。
- **P0，关池丢弃的工作缺失终态。** MultiWorldTickRuntime 的 worldDone 及 BlockEntityParallelRuntime 的重建 future 只从任务体完成。OwnerReadDemand 的预热限额、在途键和紧急标记同样依赖原任务体执行。关池丢弃已接单任务会让等待失去唤醒，或跨代保留预热状态。为独立任务登记丢弃回调，配对构图任务合并等待。验证拒绝、接受后丢弃、错误和回调清理均只发生一次。
- **P1，协作等待器自身的异常。** 读请求泵或辅助执行回调也能抛错，原 awaitCondition 会退出并提前解除生命周期延迟。记下首次异常，继续服务直至完成，恢复延迟后再传播。审查广播包、计划 tick 与 BE 组件的其它扇出点，避免把不同的所有权或后继触发条件强行合并。

## 第五轮审查，模组互斥键和规则顺序

- **P0，同一网络对象取得不同的互斥键。** stableObjectId 的 WeakHashMap 按 equals 和 hashCode 比较对象。一个可变网络在内容变化后可能找不到原键，而不同的等值网络可能被误串行化。还会在全局锁内调用模组代码。用并发弱引用按对象身份分配序号，保留 BlockPos、数字、文本的值语义，UUID 与 ResourceLocation 也按值处理。适配器应返回共享的存活网络实例或稳定的标量标识。若每次返回新包装对象，应改用内部的稳定标识。用可变散列、等值对象、并发首次解析及跨维度 UUID 验证。
- **P1，配置覆盖了后注册的适配器。** 替换整份 YAML 时需要保留原 registerRule 插到首位的语义。当前合并始终把配置置顶，导致更新后注册的适配器失效。记录本次配置在规则序列中的位置。验证加载、后注册、再次刷新、删除四个阶段，确认旧配置不累加，手工规则继续有效。
- **队列回归。** 在已有相同 Runnable 环绕和扩容用例上增加一个拥有者、四个窃取者的并发压力，检查独立任务逐项恰好一次和复用任务总数，设定超时并回收线程。

## 第六轮审查，模组通道构图

同一类相交判定出现在独立 lane 波、联合波和区域 DAG 骨架中。每对岛遍历较小足迹并查询周围九格。即使 512 个单区块岛相互远离，单次构图也要做 130816 次两两判定。独立波在调度顺序不变时还逐帧重建同一个图。PreparedWave 已持有完整的所属岛索引，包括同一区块的多个所有者。复用该索引和按派发下标去重的目标集合，对小图、大范围单岛或高度重叠的负载保留直接比较。三条路径共用建边逻辑，区域图仍按岛下标、另外两处按当前派发顺序定向。仅在同一份 PreparedWave 且派发顺序一致时复用独立波的不可变图。通过随机重排、共享边界、负坐标、空足迹、节点偏移、局部掩码和图缓存失效检查逐边一致性。分别测首次构图和稳定命中，避免把缓存收益记作首次构图加速。

### 模组图基准结果

执行 `./gradlew -I tools/kernel-benchmark/bench.gradle :arclight-common:benchLaneGraph :arclight-common:benchChunkGraph`。两个工具只使用本地命名类路径，不启动世界。LaneGraphBench 在同一个 JVM 中对照原两两判定与新构造器，每轮反转派发顺序制造一次未命中，紧接着查同一顺序，交替两种算法先后。预热 40 轮，采样 61 轮，再对 6 次独立 JVM 的中位数取中位数。比较有序边、根和偏移。表中单位为微秒，极短耗时接近系统计时器精度，命中列只表示取图开销。

| 岛分布 | 原建图 | 重建 | 同序命中 |
| --- | ---: | ---: | ---: |
| 4 个分散岛 | 1.50 | 2.10 | 0.30 |
| 64 个岛共享相同 9 个区块 | 45.55 | 44.25 | 0.10 |
| 128 个分散岛 | 149.15 | 12.60 | 0.10 |
| 128 个岛，其中 1 个覆盖 1024 个区块 | 188.85 | 21.30 | 0.10 |
| 512 个相邻单区块岛 | 2522.25 | 55.55 | 0.20 |

小图重建多了约 0.6 微秒，密集共享图仍需输出全部冲突边。回归用例另外按 128 组几何分布逐边核对并反复切换掩码。计时不包含足迹收集、组装 PreparedWave 或世界逻辑。

## 第七轮审查，取消、观察者与等待活性

- **P0，通知可被外部取消。** 无锁波把内部 waveDone 交给外部，调用方取消它会使 isDone 提前为真，宿主略过仍在运行的写者。DAG 内部另有 done，但返回的共享通知也会污染其他观察者。两种通知改为各自独立的视图，验证早订阅、晚订阅、单个观察者取消和完成钩子异常。
- **P0，最后一个排队执行者被丢弃。** 关池丢弃 DAG 执行者时只标记取消，未领取的根没有其他执行者推进。无锁波缺少丢弃处理。由取消方排空已取消的 DAG 节点，无锁波原子收回尚未领取的区间，两者都须等已开始的写者退出再报告失败。无任务被丢弃时不得误报取消。
- **P1，支持请求持续挤占回退。** CooperativeWait 在泵每次都返回 true 时永不调用 stealer。已就绪的宿主补跑可能饥饿。保留每轮先泵送和暂停参数，连续服务若干轮后也尝试一次已授权的辅助工作。用受限循环的持续请求源验证进度。

## 第八轮审查，实体后继、原版组件和计划 tick

- **P0，实体波丢失回调或提前返回。** RegionEntityBatchRuntime.executeParallelWave 提交后才启动模组和预发 BE 工作。postSubmitLaunch 或 hostOverlapPrep 抛错时 finally 只解除延迟，仍有实体写者。主线程零接单时顺序执行后直接返回，外层随即清空 serialOverlapWork，导致已经移出串行列表的宿主实体漏跑。回退也应完成进度通知和一次宿主工作。启动后的异常需汇合所有写者、独立模组波及本轮预发的 BE 图，不得从世界表中误删下一轮的图。
- **P0，动态后继和原版组件失去终态。** 实体 runActorChain 可以继续派发新的分支，工作数不能用初始提交数代替。原版 BE 的 runComponentOnWorker 或开门回调抛错会跳过本地完成计数。计划 tick 的工作线程和世界拥有者还各自维护一份权限、领取、还原和完成协议。关池丢弃这些路径的已接单任务也不会通知等待者。保留原来的根顺序、批量领取、后继方向、区域开门和宿主偷取限制。统一记录未完成业务项及已进入的写者，关门后拒绝迟到任务，等最后的写者还原上下文再退出。关池只丢弃空助手时不应误报失败。用派生子项、清理延迟、拒绝、重叠回调失败、已领取任务及晚到空助手做回归。
- **P1，广播包构建也有独立的计数器。** TickParallelRuntime.buildBroadcastPacketsParallel 的输入已是独立快照，适合使用固定区间执行器。保留小批量串行、原分片粒度、其他分片继续构造和首错上报语义，发送仍在全部成功后由宿主顺序执行。

## 第九轮审查，非游戏调用点的映射边界

NeoForge 单独运行 remapJar 时报告 5 次 Cannot resolve class，指向两个 Netty Channel 调用和三处 NeoForge IEventBus 调用。核对实际编译类路径及沙箱中的 netty-transport 4.1.97.Final、bus 8.0.5，Channel 从 ChannelOutboundInvoker 继承的 write 与 writeAndFlush 和 IEventBus.post 的描述符均与源代码相符。只有 Minecraft 方法需要按平台转换。将外部 API 的五个 @At 目标显式保留原名，继续转换宿主方法，不更改注入数量约束。比较成品两端宿主选择器、外部签名及动态导出。合成 lambda 名称用真实平台预检验证，不能为压掉警告而取消游戏侧重映射。

## 第十轮审查，线程退役与关闭预算

- **P0，最后一名执行者退役后仍接受等待。** WorkerPool.retire 从 threads 移除线程但没有拒绝新派发和结清旧队列。最后一名工作线程因硬故障退役或被 shrink 时，队列中已接受的切片和通用任务无法到达终态，SharedRuntime.ensurePool 仍能返回僵死池。最后一次退役应在发布边界关闭接单，通知尚未开始的工作。保留还在执行的旧代资源直到所属线程真正退出。若启动部分线程后失败，也要唤醒并停止已启动的线程。
- **P1，关池实际等待超过声明值。** 先等一次在途任务，然后对每个活跃线程重复整个超时。移出 threads 但仍在执行清理的线程又未被 join，terminated 可能为真。以一个截止时间为整个等待分配预算，检查原始线程数组，在等待结束后再读取活动数。验证退役最后一名执行者、排队任务释放、重试关闭，以及部分退役后仍能处理任务。该预算约束等待阶段，无法限制第三方回调自身的耗时。

## 第十一轮审查，内置自检实际走到的分支

独立调用 KernelSelfCheck 和 EntityDomainSelfCheck 发现三处确定性失败，另有一处依赖机器调度。

- 写路径用例未声明存活世界，WorldWriteGuard 在绑定载荷前即按世界生命周期拒绝写入，提交步数为零。为正例登记临时世界，继续验证独立的卸载拒绝用例。
- 容量为一的提交环第二次提交仍指向第一个计划位置，先命中 COMMIT_ORDER_VIOLATION。保留重复位置拒绝检查，使用不同的下一个位置检查 QUEUE_CAP_EXCEEDED，核对深度和拒绝数。
- 写回用例调用仅提供数字 ID 的简化数据接口，传入无更新序号的 -1，导致构造 EntityWriteBackIdentity 时异常退出。正常捕获路径读取实体的 UUID、tickCount 与可选生命周期见证。改用具有独立对象身份和非负序号的测试行，保留生产写回约束。这里没有证明存档中的实体会出现该异常。
- 超时用例用睡眠猜测工作线程的状态。以有界同步明确工作线程进入、宿主超时和迟到结果顺序，保留真实截止时间和满队列。将两套矩阵及关键计数纳入常规测试，防止用户运行内置自检时再次遇到假失败。

## 第十二轮审查，同步统一实体 DAG 与异步构图

检查 ae2c836e..95ada457 的 11 个提交、38 个文件。新增的统一实体图、分片精确邻接、提前打开 BE 分区门、按世界及区块的缓存代际、异步拓扑和广播、增量存档以及 Create 规则都进入本轮基线。保留上游的掉落物、拾取、风车字段查找和 @Coerce 修复。前文的基准只适用于相应的算法，旧版运行日志不能代表合并后的产物。

1. **P0，异步调度没有结束通知。** 新的实体、BE 波准备、beginEntityToBeDagAsync、预扫描和异步广播均有提交成功、关池丢弃、调用方继续等待的路径。成对准备中一侧先抛错也可能留下另一侧继续读。使已接单任务在丢弃时完成，拒绝时按原路径回退，等待两侧终态后才交还借用的列表。验证单池嵌套、部分拒绝、关池及先错后慢。
2. **P0，实体波的退出顺序。** 保留统一 DAG 和不相交的原版实体重叠。异步原版分支仍带独立计数和派生后继，串行重叠失败可能越过其等待。构图线程经普通数组向宿主发布 BE 句柄，异常时只等尚未完成的 future，已开门的世界图可能遗留。统一使用带写者计数的屏障，确保先等原版写者，再收敛模组波和对应 BE 图，最后还原延迟状态。保留首错，记录清理异常。
3. **P0，统一实体图重新引入了不持锁的拒绝回退。** 将新图接入同一个多键重取队列，恢复的是完整受门控节点。遵照上游的静止点约束，所有拒绝重跑的暂存写入也延至整波结束后按顺序刷新。区别被取消的节点和正常的重取。三类图都保留上游的细粒度分片边，通道之间只构造一次冲突边。
4. **P1，区域观察者跨代。** RegionTopologyWiring 的排队任务被丢弃会让 running 永远为真。evictWorld 或 clear 后旧任务仍可按世界名重新创建拓扑，覆盖新一代。把待处理快照、运行权和拓扑放进同一代对象，旧任务只能修改已摘除对象，丢弃时释放运行权。验证新快照覆盖旧快照、同名世界重建、关池重试。
5. **集成复查。** 比对增量存档的每帧预算和强制存档路径，核对新版本设备规则、区域拓扑与 fluid tick 门限，复跑现有回归、两个构图基准、沙箱矩阵和当前提交的 CI。比较对象以新基线为准，包括原有配置、Mixin 清单及拒绝码。

## 第十三轮审查，区块阶段和缓存发布

- **P0，异步任务跨过区块阶段。** 新版在 customSpawners 前依次启动广播、随机 tick 采样并完成刷怪。采样启动失败会跳过广播 join，刷怪或发包失败会跳过采样 join。两个分支各自复制了这段逻辑。合并为同一条收尾路径，正常时仍重叠三种工作。失败时等待已发布的读取者，不额外执行随机世界修改，不重发广播，保留首错。预扫描的任务在关池时也必须完成通知。检查不用推进世界的空快照、拒绝、嵌套和出错场景。
- **P1，旧快照可能在失效后发布。** PrtsChunkMapEntityMapMixin 在锁内复制 ticking holder 数组，在锁外回填。状态变化可能在两步之间已将缓存置空，随后又被覆盖为旧数组。新的异步区域观察者依赖数组身份决定是否提交。让构造与发布处在同一把锁下，命中路径仍是一次 volatile 读取。
- **P1，模组通道合并未使空间解析失效。** SpatialResolutionCache 已检查规则、熔断和自适应足迹版本，但仍能复用旧的 laneGroup。跨模组状态边会合并组，新的组可能已降级或强制串行。用合并表的版本一起判定缓存，测试先缓存再登记跨模组状态边的场景。
- **观察项。** 新增的增量存档在常规周期调用上分步保存玩家和世界，强制保存或 flush 仍经原路径。用会话级测试检查断线、卸载、预算推进和取消。fluid tick 排程在符合条件时延迟 1 到 16 tick，流体每帧预算最多 4096。保留上游策略，仍需在探索负载和依赖流体时序的模组下衡量积压和兼容性。

### 第十三轮补充，tickChunks 异常出口

普通返回的注入无法处理 createState 或第三方 tick 抛错。保留原 HEAD、RETURN 和调用点约束，增加一处 tickChunks 的 @WrapMethod 处理异常退出，汇合已发布的预扫描、释放该世界未提交的 ThreadLocal 收集批次。一个反例是 beginRandomTickBatch 见到旧批次后直接拒绝，而大区块快路径没有处理 enqueue 的 false 返回，后续随机 tick 会漏跑。补齐刷怪和随机 tick 的原版顺序回退，复用的刷怪批次只在所有使用者退出后清空归还。预扫描改由共享区间执行器直接派发，取消被丢弃的等待。新包装器必须通过实际 Mixin 织入和开关双向测试。

## 第十四轮审查，增量存档与重入

在合并后的临时存档中，携带六个模组、四个工作线程，设置 529 个强加载区块和 265 个盔甲架。达到 625 个 ticking holder 后修改 96 个区块，常规周期保存经过 35 tick 完成，随即执行的强制保存能抢占第二轮。这个结果覆盖正常路径，不能排除以下故障。

- **P0，预编码读取了另一份数据。** PrtsChunkDurableSaveMixin 用线程共享的坐标键保存 NBT，并在真正调用 save 时才读取脏版本。模组回调可以在预编码 A 后再次修改 A，或在另一维度保存同坐标 B。按坐标取旧 NBT、再按新版本清脏会丢更改。用区块对象身份和编码前的脏版本共同校验。失配走原序列化。入队分波同样按对象隔离。调用范围内保存和恢复临时批次，异常出口也释放，用调用内的局部值传递单次保存的水位记录。清脏后再次核对版本，保留并发修改。
- **P0，关池丢弃最后的编码任务。** 新增的 workerOnly 分支提交普通 Runnable 后等待私有计数归零。所有副本在运行前被丢弃时无人扣减。改用已有可感知丢弃的区间任务，等已认领的写者退出才读取。缺失的编码结果交给宿主原路径补齐。保留常规周期参数与强制保存语义。
- **P1，扫描无结果与未扫完混淆。** processUnloads 只预读前 32768 个 holder。当前缀都不脏时无条件跳过原循环，尾部的脏块会持续饥饿。未扫完时保留受原版时间预算约束的剩余机会，并用短退避控制重复扫描。
- **P1，保存回调重入。** 会话的世界回调可通过 cancelWorld 移除当前元素，随后返回 false 再次 poll 会跳过下一个世界。插件在 WorldSaveEvent 内请求强制保存时，旧会话可能把取消误记成完成，甚至覆盖嵌套调用建立的新会话。测试断线跳过、四帧间隔、分批推进、世界卸载、重入与强制抢占。常规保存和强制保存分别检查，最后重启同一份临时世界并读回标记。
