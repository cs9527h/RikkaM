# RM3-097 文档生成验收记录（2026-12-15）

## 实现范围

- `OfficeDocumentWriter`：纯 Kotlin 生成 DOCX/XLSX/PPTX 的 OOXML ZIP 包，不依赖第三方库。
  - DOCX：Title/Heading1/Heading2/ListParagraph/Normal 样式，正文段落与项目符号；
  - XLSX：单表内联字符串，列号按 26 进制展开，支持 `rows` 与 Markdown 表格；
  - PPTX：封面 + 每个 `#` 一级标题一页，正文按行拆成项目符号，含 master/layout/theme 关系；
  - 所有文本统一 XML 转义并剔除 XML 1.0 非法控制字符。
- `AndroidPdfDocumentWriter`：Android 原生 `PdfDocument`，A4 595×842，按行测量自动分页，支持中文。
- `create_document` 本地工具：格式白名单 docx/xlsx/pptx/pdf；文件名清洗（目录分隔符、控制字符、Windows 保留字符、80 字符上限）；20 MB 与 1 万行上限；写入 managed 目录并返回文档卡片。
- 助手本地工具页新增「文档导出」开关；`DocumentExportToolUI` 在工具步骤内直接渲染文档 chip，可点击打开。

## 真实打开验证（本机 LibreOffice 7.x）

生成样例（Kotlin/JVM 直接调用 writer）：

```bash
java -cp /tmp/office:<stdlib>:<coroutines> RunnerKt
```

三份文件分别为 DOCX 1.8 KB、XLSX 1.8 KB、PPTX 6.0 KB。逐个用 LibreOffice 转 PDF：

```bash
libreoffice --headless --convert-to pdf --outdir out/docx sample.docx
libreoffice --headless --convert-to pdf --outdir out/xlsx sample.xlsx
libreoffice --headless --convert-to pdf --outdir out/pptx sample.pptx
```

结果：

| 格式 | 转换结果 | 页数 | 提取文本核对 |
|---|---|---:|---|
| DOCX | `writer_pdf_Export` 成功 | 1 | 标题、三级标题、3 条项目符号、`<&>` 原样 |
| XLSX | `calc_pdf_Export` 成功 | 1 | 表头「名称/数量/备注」与 3 行数据都在 |
| PPTX | `impress_pdf_Export` 成功 | 2 | 封面 + 「项目周报」页，6 条正文都在 |

命令输出（节选）：

```
convert /tmp/docs/sample.docx -> /tmp/docs/sample.pdf using filter : writer_pdf_Export
convert /tmp/docs/sample.xlsx -> /tmp/docs/sample.pdf using filter : calc_pdf_Export
convert /tmp/docs/sample.pptx -> /tmp/docs/sample.pdf using filter : impress_pdf_Export
```

`pdfinfo`：DOCX 1 页、XLSX 1 页、PPTX 2 页；`pdftotext` 中文、项目符号与 `<&>` 均正确，没有 XML 转义泄漏。

## 自动化测试

- JVM `OfficeDocumentWriterTest` 5 例：DOCX 部件/样式/转义、XLSX 内联字符串与列号、PPTX 分页与关系部件、Markdown 表格、XML 非法控制字符。
- 仪器化 `DocumentExportInstrumentedTest` 2 例：
  - PDF 用系统 `PdfRenderer` 打开，断言长文自动分页且第一页渲染出非白像素；
  - DOCX/XLSX/PPTX 写真实文件后逐 XML 部件解析，确认 ZIP 完整。
- CI 新增 `documents` 批次，显式执行 `DocumentExportInstrumentedTest`，避免只编译不运行。

## 边界

- PPTX 只做标题页 + 文本页，没有图表、图片、主题配色与动画；复杂版式需要后续扩展。
- PDF 只做文本，表格按普通段落排版，没有列宽/边框；图片与矢量图未支持。
- XLSX 没有样式、公式、合并单元格与多 sheet；数值以字符串写入，避免格式歧义。
- 这些文件是「可打开、内容正确」的最小实现，不是完整 Office 排版引擎。