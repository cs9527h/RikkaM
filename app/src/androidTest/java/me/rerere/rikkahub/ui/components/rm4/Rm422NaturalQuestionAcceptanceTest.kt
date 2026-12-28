package me.rerere.rikkahub.ui.components.rm4

import android.content.ContentValues
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodes
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.rerere.rikkahub.data.ai.rm4.Rm4DisplayMode
import me.rerere.rikkahub.data.ai.rm4.Rm4NativeRichMedia
import me.rerere.rikkahub.data.ai.rm4.Rm4RichProtocol
import me.rerere.rikkahub.data.ai.rm4.Rm4RichSegment
import me.rerere.rikkahub.data.datastore.DisplaySetting
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.context.Navigator
import me.rerere.rikkahub.ui.theme.LocalDarkMode
import me.rerere.ui.toast.rememberToasterState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/**
 * 4.2.2 自然提问固定输出渲染验收（工作包：rm422-natural-questions）。
 *
 * 背景：任务书要求“关闭所有工具、普通 CHAT 模型、新建会话、仅输入自然问题”验收 12 个问题。
 * 当前环境没有真实外部模型 API Key，因此本类只验收【固定输出（预置模型回复）在生产解析/渲染管线下的渲染】，
 * 不代表真实模型 API 多轮生成验收；真实模型生成验收处于阻塞状态，不得计为完成。
 *
 * 管线：Rm4NativeRichMedia.prepare / Rm4RichProtocol.parse → Rm4MessageContent（生产 Compose 组件）。
 * 语料与预期断言与 scripts/rm422_natural_questions.json 保持一致；本类不针对节点电压法或任何固定样例在生产代码中硬编码分支。
 */
@RunWith(AndroidJUnit4::class)
class Rm422NaturalQuestionAcceptanceTest {
    @get:Rule val compose = createComposeRule()

    private data class NaturalQuestionFixture(
        val id: String,
        val question: String,
        val expectedPresentation: List<String>,
        val interactive: Boolean,
        val protocolUsed: Boolean,
        val fixedModelOutput: String,
        val expectedBlocks: List<String>,
        val expectedText: List<String>,
        val expectedContentDescription: List<String>,
    )

    private val fixtures = listOf(
        NaturalQuestionFixture(
            id = "rm422-q01",
            question = "教我节点电压法",
            expectedPresentation = listOf("plain_text", "equations", "stages", "calc"),
            interactive = true,
            protocolUsed = true,
            fixedModelOutput = """节点电压法是求解电路的常用方法：选一个节点作为参考点（电位为 0），对其余节点列写 KCL 方程，再联立求解各节点电压。

```rm4-ui
{"version":1,"title":"节点电压法示例","blocks":[
  {"type":"heading","kind":"h2","text":"基本步骤"},
  {"type":"stages","id":"node-voltage-stages","title":"求解步骤","items":[
    {"type":"stage","title":"选定参考节点","text":"把公共接地节点作为参考点，电位记为 0。"},
    {"type":"stage","title":"列写 KCL 方程","text":"对每个独立节点，流出节点的电流之和为 0。","expression":"\\sum I = 0"},
    {"type":"stage","title":"代入电导并求解","text":"用节点电压表示各支路电流，解出节点电压。"}
  ]},
  {"type":"math","id":"node-eq","title":"节点电压方程（两节点示例）","text":"\\frac{U_s - V_n}{R_1} = \\frac{V_n}{R_2}"},
  {"type":"science_calc","id":"node-voltage-calc","group":"node-voltage","title":"分压电路节点电压","expression":"V_n = \\frac{U_s R_2}{R_1+R_2}","variables":[
    {"name":"Us","label":"电源电压","unit":"V","min":1,"max":24,"default":12,"step":1},
    {"name":"R1","label":"电阻 R1","unit":"Ω","min":1,"max":20,"default":4,"step":1},
    {"name":"R2","label":"电阻 R2","unit":"Ω","min":1,"max":20,"default":8,"step":1}
  ],"outputs":[{"name":"Vn","expression":"Us*R2/(R1+R2)","unit":"V","digits":3,"primary":true}]}
]}
```
""",
            expectedBlocks = listOf("heading", "stages", "math", "science_calc"),
            expectedText = listOf("选定参考节点", "Vn = 8 V"),
            expectedContentDescription = listOf(),
        ),
        NaturalQuestionFixture(
            id = "rm422-q02",
            question = "从零开始教我一阶微分方程",
            expectedPresentation = listOf("plain_text", "equations", "stages"),
            interactive = true,
            protocolUsed = true,
            fixedModelOutput = """一阶微分方程是只含一阶导数、不含高阶导数的方程。先从可分离变量型入手：把未知函数与自变量分到等式两侧，再分别积分。

```rm4-ui
{"version":1,"title":"一阶微分方程入门","blocks":[
  {"type":"math","id":"ode-form","title":"可分离变量方程","text":"\\frac{dy}{dx} = f(x)\\,g(y)"},
  {"type":"stages","id":"ode-stages","title":"求解步骤","items":[
    {"type":"stage","title":"分离变量","text":"把含 y 的项与含 x 的项分别移到两侧。","expression":"\\frac{dy}{g(y)} = f(x)\\,dx"},
    {"type":"stage","title":"两侧积分","text":"对两侧分别求不定积分，保留积分常数 C。","expression":"\\int \\frac{dy}{g(y)} = \\int f(x)\\,dx + C"},
    {"type":"stage","title":"代入初值","text":"若已知初始条件，代入求出常数 C。"}
  ]},
  {"type":"math","id":"ode-solution","title":"指数增长型示例","text":"\\frac{dy}{dx} = k y \\quad\\Rightarrow\\quad y = y_0 e^{kx}"}
]}
```
""",
            expectedBlocks = listOf("math", "stages"),
            expectedText = listOf("分离变量", "两侧积分", "代入初值"),
            expectedContentDescription = listOf(),
        ),
        NaturalQuestionFixture(
            id = "rm422-q03",
            question = "解释正态分布",
            expectedPresentation = listOf("plain_text", "equations", "science_plot"),
            interactive = true,
            protocolUsed = true,
            fixedModelOutput = """正态分布是连续型概率分布，形状为对称钟形曲线；均值决定中心位置，标准差决定曲线宽窄。

```rm4-ui
{"version":1,"title":"正态分布","blocks":[
  {"type":"math","id":"normal-pdf","title":"概率密度函数","text":"f(x) = \\frac{1}{\\sigma\\sqrt{2\\pi}} e^{-\\frac{(x-\\mu)^2}{2\\sigma^2}}"},
  {"type":"science_plot","id":"normal-dist-plot","kind":"distribution","expression":"normal","title":"正态分布 PDF 与 CDF","parameters":[
    {"name":"mu","min":-5,"max":5,"default":0,"step":0.1},
    {"name":"sigma","min":0.2,"max":3,"default":1,"step":0.1}
  ]}
]}
```
""",
            expectedBlocks = listOf("math", "science_plot"),
            expectedText = listOf(),
            expectedContentDescription = listOf("科学绘图 distribution：PDF；CDF"),
        ),
        NaturalQuestionFixture(
            id = "rm422-q04",
            question = "帮我理解供给与需求",
            expectedPresentation = listOf("plain_text", "table", "chart"),
            interactive = false,
            protocolUsed = true,
            fixedModelOutput = """需求定律：价格上升，需求量下降；供给定律：价格上升，供给量上升。两条曲线相交处为市场均衡。

```rm4-ui
{"version":1,"title":"供给与需求","blocks":[
  {"type":"table","id":"supply-demand-table","title":"价格与供需量对照","columns":["价格（元）","需求量","供给量"],"rows":[["10","80","20"],["20","60","40"],["30","40","60"],["40","20","80"]]},
  {"type":"chart","id":"supply-demand-chart","kind":"line","title":"需求与供给曲线","labels":["10","20","30","40"],"series":[
    {"name":"需求量","values":[80,60,40,20],"unit":"件"},
    {"name":"供给量","values":[20,40,60,80],"unit":"件"}
  ],"xLabel":"价格（元）","yLabel":"数量（件）"}
]}
```
""",
            expectedBlocks = listOf("table", "chart"),
            expectedText = listOf("价格（元）", "需求量"),
            expectedContentDescription = listOf("通用图表 line"),
        ),
        NaturalQuestionFixture(
            id = "rm422-q05",
            question = "比较几种常见排序算法",
            expectedPresentation = listOf("table", "comparison"),
            interactive = false,
            protocolUsed = true,
            fixedModelOutput = """常见排序算法在平均时间复杂度、最坏情况、空间复杂度与稳定性上各有取舍。

```rm4-ui
{"version":1,"title":"常见排序算法比较","blocks":[
  {"type":"table","id":"sort-table","columns":["算法","平均时间","最坏时间","空间","稳定性"],"rows":[
    ["冒泡排序","O(n²)","O(n²)","O(1)","稳定"],
    ["快速排序","O(n log n)","O(n²)","O(log n)","不稳定"],
    ["归并排序","O(n log n)","O(n log n)","O(n)","稳定"],
    ["堆排序","O(n log n)","O(n log n)","O(1)","不稳定"]
  ]},
  {"type":"comparison","id":"sort-comparison","title":"选型要点","columns":["小规模","大规模","需要稳定"],"rows":[["插入/冒泡","快排/堆排","归并排序"]]}
]}
```
""",
            expectedBlocks = listOf("table", "comparison"),
            expectedText = listOf("快速排序", "归并排序"),
            expectedContentDescription = listOf(),
        ),
        NaturalQuestionFixture(
            id = "rm422-q06",
            question = "解释光合作用",
            expectedPresentation = listOf("plain_text", "stages", "callout"),
            interactive = true,
            protocolUsed = true,
            fixedModelOutput = """光合作用是植物利用光能把二氧化碳和水转化为有机物并释放氧气的过程，分为光反应与暗反应两个阶段。

```rm4-ui
{"version":1,"title":"光合作用","blocks":[
  {"type":"stages","id":"photosynthesis-stages","title":"两个阶段","items":[
    {"type":"stage","title":"光反应","text":"在类囊体薄膜上吸收光能，分解水并生成 ATP 与 NADPH。"},
    {"type":"stage","title":"暗反应","text":"在叶绿体基质中利用 ATP 与 NADPH 固定二氧化碳，合成糖类。"}
  ]},
  {"type":"callout","id":"photosynthesis-summary","title":"总反应","text":"二氧化碳 + 水 → 有机物 + 氧气，条件为光照与叶绿体。"}
]}
```
""",
            expectedBlocks = listOf("stages", "callout"),
            expectedText = listOf("光反应", "暗反应", "总反应"),
            expectedContentDescription = listOf(),
        ),
        NaturalQuestionFixture(
            id = "rm422-q07",
            question = "帮我制定一个月的学习计划",
            expectedPresentation = listOf("timeline", "table"),
            interactive = false,
            protocolUsed = true,
            fixedModelOutput = """一个月计划按四周递进：先打基础，再做练习，然后综合应用，最后复盘巩固。

```rm4-ui
{"version":1,"title":"四周学习计划","blocks":[
  {"type":"timeline","id":"plan-timeline","title":"周进度","items":[
    {"type":"item","title":"第 1 周：基础","text":"通读核心概念，整理笔记与术语表。"},
    {"type":"item","title":"第 2 周：练习","text":"完成配套例题与基础习题。"},
    {"type":"item","title":"第 3 周：应用","text":"做综合项目，连接知识点。"},
    {"type":"item","title":"第 4 周：复盘","text":"错题回顾、模拟测验并查漏补缺。"}
  ]},
  {"type":"table","id":"plan-table","title":"每周安排","columns":["周次","重点任务","产出"],"rows":[
    ["第 1 周","概念学习","笔记与术语表"],
    ["第 2 周","习题训练","错题记录"],
    ["第 3 周","综合项目","可运行示例"],
    ["第 4 周","复盘测验","总结清单"]
  ]}
]}
```
""",
            expectedBlocks = listOf("timeline", "table"),
            expectedText = listOf("第 1 周：基础", "复盘测验"),
            expectedContentDescription = listOf(),
        ),
        NaturalQuestionFixture(
            id = "rm422-q08",
            question = "什么是复利？",
            expectedPresentation = listOf("plain_text", "equations", "calc"),
            interactive = true,
            protocolUsed = true,
            fixedModelOutput = """复利是把每期产生的利息并入本金，下期利息按新本金再计算，即“利滚利”。

```rm4-ui
{"version":1,"title":"复利计算","blocks":[
  {"type":"math","id":"compound-formula","title":"复利终值公式","text":"F = P_0(1+r)^n"},
  {"type":"science_calc","id":"compound-calc","group":"compound","title":"复利终值与利息","variables":[
    {"name":"P0","label":"本金","unit":"元","min":100,"max":100000,"default":1000,"step":100},
    {"name":"r","label":"年利率","unit":"","min":0.01,"max":0.2,"default":0.1,"step":0.01},
    {"name":"n","label":"年数","unit":"年","min":1,"max":30,"default":3,"step":1}
  ],"outputs":[
    {"name":"F","expression":"P0*(1+r)^n","unit":"元","digits":4,"primary":true},
    {"name":"I","expression":"P0*((1+r)^n - 1)","unit":"元","digits":4}
  ]}
]}
```
""",
            expectedBlocks = listOf("math", "science_calc"),
            expectedText = listOf("F = 1331 元", "I = 331 元"),
            expectedContentDescription = listOf(),
        ),
        NaturalQuestionFixture(
            id = "rm422-q09",
            question = "帮我分析这组数据",
            expectedPresentation = listOf("plain_text", "table", "chart"),
            interactive = false,
            protocolUsed = true,
            fixedModelOutput = """以下为一组样例月度数据：先用表格列出原始数值，再用柱状图观察趋势；真实场景中数据来自你提供的文件或粘贴内容。

```rm4-ui
{"version":1,"title":"样例数据分析","blocks":[
  {"type":"table","id":"data-table","columns":["月份","数值"],"rows":[["1 月","18"],["2 月","22"],["3 月","25"],["4 月","31"],["5 月","28"],["6 月","35"]]},
  {"type":"chart","id":"data-chart","kind":"bar","title":"月度数值","labels":["1 月","2 月","3 月","4 月","5 月","6 月"],"series":[{"name":"数值","values":[18,22,25,31,28,35]}],"yLabel":"数值"}
]}
```
""",
            expectedBlocks = listOf("table", "chart"),
            expectedText = listOf("月份", "1 月"),
            expectedContentDescription = listOf("通用图表 bar"),
        ),
        NaturalQuestionFixture(
            id = "rm422-q10",
            question = "帮我写一封请假邮件",
            expectedPresentation = listOf("plain_text"),
            interactive = false,
            protocolUsed = false,
            fixedModelOutput = """尊敬的老师：

您好！我因身体不适，需要请假一天（本周三），期间落下的课程与作业我会及时补上。

恳请批准。

学生：李明
""",
            expectedBlocks = listOf(),
            expectedText = listOf("尊敬的老师", "请假"),
            expectedContentDescription = listOf(),
        ),
        NaturalQuestionFixture(
            id = "rm422-q11",
            question = "解释电容的作用",
            expectedPresentation = listOf("plain_text", "equations", "calc"),
            interactive = true,
            protocolUsed = true,
            fixedModelOutput = """电容用于储存电荷与电能，常见作用包括滤波、耦合、旁路和稳定电压。电容两端电压不能突变，充放电需要时间。

```rm4-ui
{"version":1,"title":"电容作用","blocks":[
  {"type":"math","id":"cap-charge","title":"电荷与储能","text":"Q = C U, \\quad W = \\frac{1}{2} C U^2"},
  {"type":"science_calc","id":"cap-calc","group":"capacitor","title":"电容电荷与储能","variables":[
    {"name":"C","label":"电容 C","unit":"µF","min":1,"max":100,"default":10,"step":1},
    {"name":"U","label":"电压 U","unit":"V","min":1,"max":24,"default":12,"step":1}
  ],"outputs":[
    {"name":"Q","expression":"C*U","unit":"µC","digits":3,"primary":true},
    {"name":"W","expression":"0.5*C*U*U","unit":"µJ","digits":3}
  ]}
]}
```
""",
            expectedBlocks = listOf("math", "science_calc"),
            expectedText = listOf("Q = 120 µC", "W = 720 µJ"),
            expectedContentDescription = listOf(),
        ),
        NaturalQuestionFixture(
            id = "rm422-q12",
            question = "你好",
            expectedPresentation = listOf("plain_text"),
            interactive = false,
            protocolUsed = false,
            fixedModelOutput = """你好！有什么我可以帮你的吗？""",
            expectedBlocks = listOf(),
            expectedText = listOf("你好"),
            expectedContentDescription = listOf(),
        ),
    )

    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
    @Composable
    private fun NaturalQuestionHost(settings: Settings, content: @Composable () -> Unit) {
        CompositionLocalProvider(
            LocalSettings provides settings,
            LocalNavController provides remember { Navigator(mutableListOf()) },
            LocalToaster provides rememberToasterState(),
            LocalDarkMode provides false,
            LocalRm4UiLanguage provides Rm4UiLanguage.ZH,
        ) {
            MaterialExpressiveTheme(colorScheme = lightColorScheme()) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                    contentColor = MaterialTheme.colorScheme.onBackground,
                    content = content,
                )
            }
        }
    }

    private fun saveScreenshot(name: String, tag: String) {
        compose.waitForIdle()
        val image = compose.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.filesDir, "rm4-screens").also { it.mkdirs() }
        val file = File(dir, name)
        FileOutputStream(file).use { output -> image.compress(Bitmap.CompressFormat.PNG, 100, output) }
        assertTrue("screenshot not saved: ${file.absolutePath}", file.isFile && file.length() > 0L)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/RikkaM-RM4")
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                context.contentResolver.openOutputStream(uri)?.use { output ->
                    image.compress(Bitmap.CompressFormat.PNG, 100, output)
                }
            }
        }
    }

    @Test
    fun naturalQuestionsRenderThroughProductionPipelineWithoutPromptHints() {
        // 1. 生产解析/准备管线（纯数据断言，可逐题执行）：
        //    协议问题必须被识别为富媒体文档且解析无错误；纯文本问题保持无协议。
        fixtures.forEach { fixture ->
            val prepared = Rm4NativeRichMedia.prepare(fixture.fixedModelOutput, streaming = false)
            val parsed = Rm4RichProtocol.parse(fixture.fixedModelOutput)
            val blocks = prepared.result.segments
                .filterIsInstance<Rm4RichSegment.Component>()
                .flatMap { it.document.blocks }
            if (fixture.protocolUsed) {
                assertTrue("${fixture.id}: 应解析出富媒体协议组件", blocks.isNotEmpty())
                assertTrue("${fixture.id}: 协议解析错误：${parsed.errors.joinToString("; ")}", parsed.errors.isEmpty())
                fixture.expectedBlocks.forEach { type ->
                    assertTrue("${fixture.id}: 缺少预期组件 $type", blocks.any { it.normalizedType == type })
                }
            } else {
                assertTrue("${fixture.id}: 纯文本回答不应出现协议组件", blocks.isEmpty())
                assertFalse("${fixture.id}: 纯文本回答不得包含 rm4-ui 协议标记", fixture.fixedModelOutput.contains("rm4-ui"))
                assertTrue("${fixture.id}: 纯文本回答应保持简洁", fixture.fixedModelOutput.trim().length <= 120)
            }
        }

        // 2. 只调用一次 setContent，通过可变索引切换 12 题（Compose 测试规则不允许重复 setContent）。
        var currentIndex by mutableStateOf(0)
        val settings = Settings(displaySetting = DisplaySetting(enableRichUi = true))
        compose.setContent {
            NaturalQuestionHost(settings = settings) {
                val fixture = fixtures[currentIndex]
                key(fixture.id) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .testTag("rm422-natural-root")
                            .verticalScroll(rememberScrollState()),
                    ) {
                        Rm4MessageContent(
                            content = fixture.fixedModelOutput,
                            streaming = false,
                            displayMode = Rm4DisplayMode.COMFORTABLE,
                        )
                    }
                }
            }
        }

        fixtures.forEachIndexed { index, fixture ->
            compose.runOnIdle { currentIndex = index }
            compose.waitForIdle()

            // 3. 经生产 Rm4MessageContent 渲染（普通 CHAT 模型、无工具、无额外提示词）。
            val rootNode = compose.onNodeWithTag("rm422-natural-root").fetchSemanticsNode()
            assertTrue("${fixture.id}: 渲染根节点尺寸为空", rootNode.size.width > 0 && rootNode.size.height > 0)

            // 4. 等待后台科学绘图采样完成，避免停留在“采样计算中…”占位。
            if (fixture.expectedContentDescription.any { it.contains("科学绘图") }) {
                compose.waitUntil(timeoutMillis = 15_000) {
                    compose.onAllNodesWithText("采样计算中…", substring = true).fetchSemanticsNodes().isEmpty()
                }
            }

            // 5. 关键语义文本断言（以渲染器实际中文文案为准；同一文本可能出现在多处，用 onAllNodes 容忍多个节点）。
            fixture.expectedText.forEach { text ->
                compose.waitUntil(timeoutMillis = 10_000) {
                    compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
                }
                assertTrue(
                    "${fixture.id}: 缺少预期文本 $text",
                    compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty(),
                )
            }
            fixture.expectedContentDescription.forEach { desc ->
                compose.waitUntil(timeoutMillis = 10_000) {
                    compose.onAllNodes(hasContentDescription(desc, substring = true)).fetchSemanticsNodes().isNotEmpty()
                }
                assertTrue(
                    "${fixture.id}: 缺少预期语义描述 $desc",
                    compose.onAllNodes(hasContentDescription(desc, substring = true)).fetchSemanticsNodes().isNotEmpty(),
                )
            }

            // 6. 协议源码 / 内部 JSON 键不得暴露给用户。
            assertTrue(
                "${fixture.id}: 内部 JSON 键不应暴露",
                compose.onAllNodesWithText("\"blocks\"", substring = true).fetchSemanticsNodes().isEmpty(),
            )
            assertTrue(
                "${fixture.id}: 内部 JSON 键不应暴露",
                compose.onAllNodesWithText("\"version\"", substring = true).fetchSemanticsNodes().isEmpty(),
            )

            // 7. 每题留一张截图供 CI misc artifact 归档（MediaStore 兼容 Q 前后版本）。
            saveScreenshot("rm422-natural-%02d-%s.png".format(index + 1, fixture.id), "rm422-natural-root")
        }
    }
}
