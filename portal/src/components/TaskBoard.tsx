import { CheckCircle2, Clock, Copy, Search, Sparkles } from 'lucide-react'
import type { CommunityTask, DifficultyKey, TaskStatusKey, TrackKey } from '../types'
import { Reveal, SlidingPillTabs } from './MotionPrimitives'

interface TaskBoardProps {
  tasks: CommunityTask[]
  track: TrackKey | 'all'
  onTrackChange: (track: TrackKey | 'all') => void
  status: TaskStatusKey | 'all'
  onStatusChange: (status: TaskStatusKey | 'all') => void
  onlyGoodFirst: boolean
  onToggleGoodFirst: () => void
  query: string
  onQueryChange: (q: string) => void
  onOpenTask: (task: CommunityTask) => void
  onCopyPrompt: (task: CommunityTask) => void
}

const TRACK_OPTIONS: Array<{ value: TrackKey | 'all'; label: string }> = [
  { value: 'all', label: '全部赛道' },
  { value: 'android', label: 'Android 宿主' },
  { value: 'desktop', label: 'Desktop' },
  { value: 'ecosystem', label: '插件生态' },
  { value: 'tooling', label: '工程与构建' },
  { value: 'portal', label: '社区门户' },
]

const STATUS_OPTIONS: Array<{ value: TaskStatusKey | 'all'; label: string }> = [
  { value: 'available', label: '可认领' },
  { value: 'claimed', label: '开发中' },
  { value: 'done', label: '已完成' },
  { value: 'all', label: '全部' },
]

function difficultyBadgeStyle(diff: DifficultyKey) {
  if (diff === 'good-first') {
    return {
      backgroundColor: 'var(--good-bg)',
      color: 'var(--good-fg)',
      borderColor: 'var(--good-border)',
    }
  }
  if (diff === 'advanced') {
    return {
      backgroundColor: 'var(--adv-bg)',
      color: 'var(--adv-fg)',
      borderColor: 'var(--adv-border)',
    }
  }
  return {
    backgroundColor: 'var(--surface-sub)',
    color: 'var(--fg-secondary)',
    borderColor: 'var(--border)',
  }
}

export function TaskBoard({
  tasks,
  track,
  onTrackChange,
  status,
  onStatusChange,
  onlyGoodFirst,
  onToggleGoodFirst,
  query,
  onQueryChange,
  onOpenTask,
  onCopyPrompt,
}: TaskBoardProps) {
  return (
    <Reveal>
      <section id="tasks" className="space-y-5">
        <div className="flex flex-col md:flex-row md:items-center justify-between gap-3">
          <h2 className="text-lg font-semibold tracking-tight">任务领取台</h2>

          <div className="relative w-full md:w-72">
            <Search
              className="w-3.5 h-3.5 absolute left-3.5 top-1/2 -translate-y-1/2 pointer-events-none"
              style={{ color: 'var(--fg-muted)' }}
            />
            <input
              type="text"
              value={query}
              onChange={(e) => onQueryChange(e.target.value)}
              placeholder="搜索 #编号、关键词或文件名..."
              className="w-full pl-9 pr-3.5 py-2 text-xs rounded-full border outline-none"
              style={{
                backgroundColor: 'var(--surface)',
                borderColor: 'var(--border)',
                color: 'var(--fg)',
              }}
            />
          </div>
        </div>

        {/* 统一编辑风筛选条：SlidingPillTabs + 轻量新手开关 */}
        <div className="flex flex-col xl:flex-row xl:items-center justify-between gap-3">
          <SlidingPillTabs
            layoutId="tasks-track-tabs"
            size="sm"
            wrapOnMobile
            value={track}
            onChange={onTrackChange}
            options={TRACK_OPTIONS}
          />

          <div className="flex flex-wrap items-center gap-2">
            <SlidingPillTabs
              layoutId="tasks-status-tabs"
              size="sm"
              value={status}
              onChange={onStatusChange}
              options={STATUS_OPTIONS}
            />

            <button
              type="button"
              onClick={onToggleGoodFirst}
              className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-full border text-xs font-medium cursor-pointer transition"
              style={
                onlyGoodFirst
                  ? {
                      backgroundColor: 'var(--teal-soft)',
                      color: 'var(--teal)',
                      borderColor: 'var(--teal-soft-border)',
                    }
                  : {
                      backgroundColor: 'var(--surface)',
                      color: 'var(--fg-secondary)',
                      borderColor: 'var(--border)',
                    }
              }
            >
              <Sparkles className="w-3.5 h-3.5" />
              <span>新手友好</span>
            </button>
          </div>
        </div>

        {/* 卡片列表 */}
        {tasks.length === 0 ? (
          <div
            className="p-10 rounded-2xl border text-center text-sm space-y-2"
            style={{ backgroundColor: 'var(--surface)', borderColor: 'var(--border)', color: 'var(--fg-muted)' }}
          >
            <p className="font-medium" style={{ color: 'var(--fg)' }}>
              当前筛选条件下没有匹配的任务
            </p>
            <p className="text-xs">可以切换“全部赛道”或“全部”状态查看更多任务。</p>
          </div>
        ) : (
          <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
            {tasks.map((task) => (
              <article
                key={`${task.repo || 'OH-MY-HITA'}#${task.number}`}
                onClick={() => onOpenTask(task)}
                className="p-5 rounded-2xl border shadow-soft cursor-pointer flex flex-col justify-between gap-4 transition hover:-translate-y-0.5"
                style={{
                  backgroundColor: 'var(--surface)',
                  borderColor: 'var(--border)',
                }}
              >
                <div className="space-y-2.5">
                  <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
                    <div className="flex flex-wrap items-center gap-1.5">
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
                        style={difficultyBadgeStyle(task.difficulty)}
                      >
                        {task.difficultyLabel}
                      </span>
                      <span
                        className="px-2 py-0.5 rounded-full border text-[11px]"
                        style={{
                          backgroundColor: 'var(--surface-sub)',
                          borderColor: 'var(--border)',
                          color: 'var(--fg-muted)',
                        }}
                      >
                        {task.trackLabel}
                      </span>
                    </div>

                    <span className="inline-flex items-center gap-1 text-[11px]" style={{ color: 'var(--fg-muted)' }}>
                      {task.status === 'done' ? (
                        <CheckCircle2 className="w-3.5 h-3.5" style={{ color: 'var(--teal)' }} />
                      ) : task.status === 'claimed' ? (
                        <Clock className="w-3.5 h-3.5" style={{ color: 'var(--warn-fg)' }} />
                      ) : (
                        <span className="w-2 h-2 rounded-full" style={{ backgroundColor: 'var(--good-fg)' }} />
                      )}
                      <span>{task.statusLabel}</span>
                      {task.assignees.length > 0 && (
                        <span className="font-mono">@{task.assignees[0].login}</span>
                      )}
                    </span>
                  </div>

                  <h3 className="font-semibold text-sm sm:text-[15px] leading-snug">{task.title}</h3>
                </div>

                <div
                  className="pt-3 border-t flex items-center justify-end gap-2 text-xs"
                  style={{ borderColor: 'var(--border)' }}
                >
                  <button
                    type="button"
                    onClick={(e) => {
                      e.stopPropagation()
                      onCopyPrompt(task)
                    }}
                    className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-full border cursor-pointer transition hover:opacity-85"
                    style={{
                      backgroundColor: 'var(--surface-sub)',
                      borderColor: 'var(--border)',
                      color: 'var(--fg)',
                    }}
                  >
                    <Copy className="w-3 h-3" />
                    <span>复制给 AI</span>
                  </button>
                  <button
                    type="button"
                    onClick={(e) => {
                      e.stopPropagation()
                      onOpenTask(task)
                    }}
                    className="px-3.5 py-1.5 rounded-full font-medium text-white cursor-pointer transition hover:opacity-90"
                    style={{ backgroundColor: 'var(--accent)' }}
                  >
                    {task.status === 'available' ? '去认领 →' : '查看详情 →'}
                  </button>
                </div>
              </article>
            ))}
          </div>
        )}
      </section>
    </Reveal>
  )
}
