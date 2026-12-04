# 安卓助手的校园参考资料

助手从应用内置或用户主动导入的版本化快照读取校历和校巴，不访问登录页面，也不推算未公开班次。查询结果始终带北京时间、版本、更新日、覆盖区间和来源。系统在无法确认时返回 `not_available`。

- 内置校历来自[深圳校区教务部秋季学期公告](https://due.hitsz.edu.cn/info/1052/8511.htm)。没有在无需认证的公告正文中核实的假期、调休或考试节点不入库。
- [深圳大学城试运行穿梭巴士公告](https://www.sznews.com/news/content/2026-08/24/content_32155066.htm)仅用于公告覆盖期间的日期。过期后只给历史来源，不将其当作现行时刻表，不据此判断停运。
- 在助手「＋ → 导入校历 / 校巴 JSON」可导入经自己核实的新快照，或恢复内置资料。文件上限 64 KiB。导入文件不上传；当你向助手查询时，对应记录会作为工具结果提供给模型。不要在文件里放身份、课表或凭据。

格式与 [内置样本](../app/src/main/assets/campus_reference_hitsz.json) 相同：顶层需包含 `version`、`updated`、`calendar`、`shuttles`。日期均为 `YYYY-MM-DD`，`from` 与 `through` 含首尾；来源使用不含凭据或查询参数的 HTTPS URL。校历类别为 `term`、`registration`、`holiday`、`makeup`、`exam`。班车时段 `windows` 使用当天 `HH:mm`、计划间隔 `headway`，时段不可重叠。两个列表可各自为空，但至少应有一条记录。

## 附件预览

附件仍由用户决定是否发送。PDF 按页、Excel 按工作表和单元格地址、PowerPoint 按幻灯片分段，Word 与 PowerPoint 尽量保留表格列边界。预览最多 5000 字，并区分文件字节上限、Office 展开上限及结构截断；PDF 最多 10 页，Excel 最多 3 表 / 每表 100 行 / 每行 20 个单元格，PowerPoint 最多 20 张。扫描件不做 OCR；密码保护文件需由用户自行解密重导。
