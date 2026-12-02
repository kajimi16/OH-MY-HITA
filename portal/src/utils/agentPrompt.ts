import type { CommunityTask } from '../types'

export function buildAgentPrompt(task: CommunityTask, repo = 'kajimi16/OH-MY-HITA'): string {
  const entries =
    task.entries.length > 0
      ? task.entries.map((entry) => `   - ${entry}`).join('\n')
      : '   - 请先检索仓库对应模块目录'
  const checklist =
    task.checklist.length > 0
      ? task.checklist.map((item) => `   - [ ] ${item}`).join('\n')
      : '   - [ ] 完成需求目标并补充相应单元测试'
  const verify =
    task.verifyCmd.trim() ||
    './gradlew :verifyMarketIndex :verifyPluginBoundary :verifyApiAbi'
  const verifyBlock = verify.includes('verify_no_pii.py')
    ? verify
    : `${verify}\n   python scripts/verify_no_pii.py --staged`

  const isBug = task.kind === 'bug' || task.labels.includes('bug')
  const headerLine = isBug
    ? `请帮我修复 ${repo} 的社区 Bug 任务 #${task.number}：${task.title}`
    : `请帮我完成 ${repo} 的社区任务 #${task.number}：${task.title}`
  const bodyLabel = isBug ? '问题复现与背景：' : '任务背景与目标：'

  return [
    headerLine,
    '',
    bodyLabel,
    task.goal || task.summary,
    '',
    '执行规范：',
    '1. 先阅读仓库根目录 AGENTS.md 与 CONTRIBUTING.md，严格遵守插件依赖边界与隐私脱敏红线。',
    `2. 推荐入口文件：\n${entries}`,
    `3. 验收标准：\n${checklist}`,
    `4. 本地验证命令：\n   ${verifyBlock}`,
    `5. 提交 PR 时按 .github/pull_request_template.md 填写中文说明与实测结果，并写上 Closes #${task.number}。`,
  ].join('\n')
}
