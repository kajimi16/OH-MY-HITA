import { Fragment, useEffect } from 'react'
import { Bot, CheckSquare, ExternalLink, Terminal, X } from 'lucide-react'
import { AnimatePresence, motion } from 'motion/react'
import type { CommunityTask } from '../types'

interface TaskDrawerProps {
  task: CommunityTask | null
  onClose: () => void
  onClaimAndOpen: (task: CommunityTask) => void
  onCopyPrompt: (task: CommunityTask) => void
  onCopyText: (text: string, msg: string) => void
}

function renderInlineCode(text: string) {
  const parts = text.split(/(`[^`]+`)/g)
  return parts.map((part, idx) => {
    if (part.startsWith('`') && part.endsWith('`') && part.length >= 2) {
      return (
        <code
          key={idx}
          className="px-1.5 py-0.5 mx-0.5 rounded-md border font-mono text-[0.88em] break-all"
          style={{
            backgroundColor: 'var(--surface-sub)',
            borderColor: 'var(--border)',
            color: 'var(--fg)',
          }}
        >
          {part.slice(1, -1)}
        </code>
      )
    }
    return <Fragment key={idx}>{part}</Fragment>
  })
}

export function TaskDrawer({
  task,
  onClose,
  onClaimAndOpen,
  onCopyPrompt,
  onCopyText,
}: TaskDrawerProps) {
  useEffect(() => {
    if (!task) return
    const prevOverflow = document.body.style.overflow
    document.body.style.overflow = 'hidden'
    const handler = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose()
    }
    window.addEventListener('keydown', handler)
    return () => {
      document.body.style.overflow = prevOverflow
      window.removeEventListener('keydown', handler)
    }
  }, [task, onClose])

  const repoSlug = task?.repo || 'kajimi16/OH-MY-HITA'
  const cliCmd = task
    ? repoSlug === 'kajimi16/OH-MY-HITA'
      ? `python scripts/hita_tasks.py claim ${task.number}`
      : `gh issue comment ${task.number} --repo ${repoSlug} --body "/认领"`
    : ''

  return (
    <AnimatePresence>
      {task && (
        <motion.div
          key="task-drawer-backdrop"
          initial={{ opacity: 0 }}
          animate={{ opacity: 1 }}
          exit={{ opacity: 0 }}
          transition={{ duration: 0.2 }}
          className="fixed inset-0 z-50 flex items-stretch justify-end bg-black/50 backdrop-blur-xs"
          onClick={(e) => {
            if (e.target === e.currentTarget) onClose()
          }}
        >
          <motion.aside
            key={`task-drawer-${repoSlug}#${task.number}`}
            initial={{ x: '100%' }}
            animate={{ x: 0 }}
            exit={{ x: '100%' }}
            transition={{ type: 'spring', stiffness: 380, damping: 36 }}
            className="w-full max-w-xl h-full overflow-y-auto p-5 sm:p-6 shadow-2xl border-l flex flex-col justify-between gap-5"
            style={{
              backgroundColor: 'var(--surface)',
              borderColor: 'var(--border)',
              color: 'var(--fg)',
            }}
          >
            <div className="space-y-5">
              <div
                className="flex items-start justify-between gap-3 pb-4 border-b"
                style={{ borderColor: 'var(--border)' }}
              >
                <div>
                  <div className="flex flex-wrap items-center gap-2 text-xs">
                    <span className="font-mono font-bold" style={{ color: 'var(--accent)' }}>
                      #{task.number}
                    </span>
                    {task.repoShort && task.repo !== 'kajimi16/OH-MY-HITA' && (
                      <span
                        className="px-2 py-0.5 rounded-full border text-[11px] font-mono"
                        style={{
                          backgroundColor: 'var(--surface-sub)',
                          borderColor: 'var(--border-strong)',
                          color: 'var(--fg)',
                        }}
                      >
                        {task.repoShort}
                      </span>
                    )}
                    {(task.kind === 'bug' || task.labels.includes('bug')) && (
                      <span
                        className="px-2 py-0.5 rounded-full border text-[11px] font-medium"
                        style={{
                          backgroundColor: 'var(--adv-bg)',
                          color: 'var(--adv-fg)',
                          borderColor: 'var(--adv-border)',
                        }}
                      >
                        Bug 修复
                      </span>
                    )}
                    <span
                      className="px-2 py-0.5 rounded-full border text-[11px]"
                      style={{
                        backgroundColor: 'var(--surface-sub)',
                        borderColor: 'var(--border)',
                      }}
                    >
                      {task.difficultyLabel}
                    </span>
                    <span
                      className="px-2 py-0.5 rounded-full border text-[11px]"
                      style={{
                        backgroundColor: 'var(--surface-sub)',
                        borderColor: 'var(--border)',
                      }}
                    >
                      {task.trackLabel}
                    </span>
                    <span
                      className="px-2 py-0.5 rounded-full border text-[11px]"
                      style={{
                        backgroundColor: 'var(--surface-sub)',
                        borderColor: 'var(--border)',
                      }}
                    >
                      {task.statusLabel}
                    </span>
                  </div>
                  <h2 className="text-base sm:text-lg font-semibold mt-2.5 leading-snug">
                    {renderInlineCode(task.title)}
                  </h2>
                </div>

                <button
                  type="button"
                  onClick={onClose}
                  aria-label="关闭任务详情"
                  className="p-2 rounded-full border cursor-pointer transition hover:opacity-80 shrink-0"
                  style={{
                    backgroundColor: 'var(--surface-sub)',
                    borderColor: 'var(--border)',
                  }}
                >
                  <X className="w-4 h-4" />
                </button>
              </div>

              <div className="space-y-5 text-xs sm:text-sm">
                <div>
                  <div
                    className="text-xs font-semibold tracking-wide mb-2"
                    style={{ color: 'var(--fg-muted)' }}
                  >
                    任务背景与目标
                  </div>
                  <p className="leading-relaxed whitespace-pre-line" style={{ color: 'var(--fg-secondary)' }}>
                    {renderInlineCode(task.goal || task.summary)}
                  </p>
                </div>

                {task.checklist.length > 0 && (
                  <div>
                    <div
                      className="text-xs font-semibold tracking-wide mb-2"
                      style={{ color: 'var(--fg-muted)' }}
                    >
                      验收标准（完成定义）
                    </div>
                    <ul className="space-y-2">
                      {task.checklist.map((item, idx) => (
                        <li
                          key={idx}
                          className="flex items-start gap-2 text-xs sm:text-sm leading-relaxed"
                          style={{ color: 'var(--fg-secondary)' }}
                        >
                          <CheckSquare className="w-4 h-4 shrink-0 mt-0.5" style={{ color: 'var(--teal)' }} />
                          <span>{renderInlineCode(item)}</span>
                        </li>
                      ))}
                    </ul>
                  </div>
                )}

                {task.entries.length > 0 && (
                  <div>
                    <div
                      className="text-xs font-semibold tracking-wide mb-2"
                      style={{ color: 'var(--fg-muted)' }}
                    >
                      推荐入口文件
                    </div>
                    <div className="space-y-1.5">
                      {task.entries.map((entry, idx) => (
                        <div
                          key={idx}
                          className="font-mono text-xs px-3 py-2 rounded-xl border break-all"
                          style={{
                            backgroundColor: 'var(--surface-sub)',
                            borderColor: 'var(--border)',
                          }}
                        >
                          {entry}
                        </div>
                      ))}
                    </div>
                  </div>
                )}

                {task.verifyCmd && (
                  <div>
                    <div
                      className="text-xs font-semibold tracking-wide mb-2"
                      style={{ color: 'var(--fg-muted)' }}
                    >
                      本地验证命令
                    </div>
                    <pre
                      className="text-xs p-3.5 rounded-xl overflow-x-auto font-mono"
                      style={{ backgroundColor: 'var(--code-bg)', color: 'var(--code-fg)' }}
                    >
                      <code>{task.verifyCmd}</code>
                    </pre>
                  </div>
                )}

                <div
                  className="p-3.5 rounded-2xl border text-xs space-y-2"
                  style={{ backgroundColor: 'var(--surface-sub)', borderColor: 'var(--border)' }}
                >
                  <div className="flex items-center justify-between gap-2">
                    <span className="inline-flex items-center gap-1.5 font-semibold">
                      <Terminal className="w-3.5 h-3.5" style={{ color: 'var(--accent)' }} />
                      <span>终端一键认领（使用 gh CLI）</span>
                    </span>
                    <button
                      type="button"
                      onClick={() => onCopyText(cliCmd, '已复制终端认领命令！')}
                      className="px-2.5 py-1 rounded-full border text-[11px] font-medium cursor-pointer transition hover:opacity-85"
                      style={{ backgroundColor: 'var(--surface)', borderColor: 'var(--border-strong)' }}
                    >
                      复制命令
                    </button>
                  </div>
                  <code className="block font-mono break-all" style={{ color: 'var(--accent)' }}>
                    {cliCmd}
                  </code>
                </div>
              </div>
            </div>

            <div
              className="pt-4 border-t flex flex-col sm:flex-row gap-2.5"
              style={{ borderColor: 'var(--border)' }}
            >
              <button
                type="button"
                onClick={() => onClaimAndOpen(task)}
                className="flex-1 inline-flex items-center justify-center gap-1.5 px-4 py-2.5 rounded-full text-xs font-medium text-white cursor-pointer transition hover:opacity-90"
                style={{ backgroundColor: 'var(--accent)' }}
              >
                <ExternalLink className="w-3.5 h-3.5" />
                <span>复制 /认领 并直达 Issue #{task.number}</span>
              </button>

              <button
                type="button"
                onClick={() => onCopyPrompt(task)}
                className="flex-1 inline-flex items-center justify-center gap-1.5 px-4 py-2.5 rounded-full border text-xs font-medium cursor-pointer transition hover:opacity-85"
                style={{
                  backgroundColor: 'var(--surface-sub)',
                  borderColor: 'var(--border-strong)',
                  color: 'var(--fg)',
                }}
              >
                <Bot className="w-3.5 h-3.5" />
                <span>复制 AI Agent 任务包</span>
              </button>
            </div>
          </motion.aside>
        </motion.div>
      )}
    </AnimatePresence>
  )
}
