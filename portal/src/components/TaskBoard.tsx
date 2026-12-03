import { CheckCircle2, Clock, Copy, Search, Sparkles } from 'lucide-react'
import type { CommunityTask, DifficultyKey, TaskStatusKey, TrackKey } from '../types'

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

const TRACK_TABS: Array<[TrackKey | 'all', string]> = [
  ['all', '全部赛道'],
  ['android', 'Android 宿主与 AI'],
  ['desktop', 'Compose Desktop'],
  ['tooling', '工具链与工程'],
  ['campus', '一校三区扩圈'],
]

const STATUS_TABS: Array<[TaskStatusKey | 'all', string]> = [
  ['available', '可认领'],
  ['claimed', '开发中'],
  ['done', '已完成'],
  ['all', '全部状态'],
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
    color: 'var(--fg)',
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
    <section id="tasks" className="space-y-4">
      <div className="flex flex-col md:flex-row md:items-center justify-between gap-3">
        <h2 className="text-base sm:text-lg font-semibold">任务领取台</h2>

        <div className="relative w-full md:w-72">
          <Search
            className="w-3.5 h-3.5 absolute left-3 top-1/2 -translate-y-1/2 pointer-events-none"
            style={{ color: 'var(--fg-muted)' }}
          />
          <input
            type="text"
            value={query}
            onChange={(e) => onQueryChange(e.target.value)}
            placeholder="搜索 #编号、关键词或文件名..."
            className="w-full pl-8 pr-3 py-1.5 text-xs rounded-lg border outline-none"
            style={{
              backgroundColor: 'var(--surface)',
              borderColor: 'var(--border-strong)',
              color: 'var(--fg)',
            }}
          />
        </div>
      </div>

      {/* 筛选条 */}
      <div className="flex flex-wrap items-center justify-between gap-2.5 text-xs">
        <div className="flex flex-wrap items-center gap-1.5">
          {TRACK_TABS.map(([k, label]) => {
            const active = track === k
            return (
              <button
                key={k}
                type="button"
                onClick={() => onTrackChange(k)}
                className="px-3 py-1.5 rounded-full border cursor-pointer transition font-medium"
                style={
                  active
                    ? { backgroundColor: 'var(--accent)', color: '#fff', borderColor: 'var(--accent)' }
                    : { backgroundColor: 'var(--surface)', color: 'var(--fg)', borderColor: 'var(--border-strong)' }
                }
              >
                {label}
              </button>
            )
          })}
        </div>

        <div className="flex flex-wrap items-center gap-1.5">
          <button
            type="button"
            onClick={onToggleGoodFirst}
            className="inline-flex items-center gap-1 px-3 py-1.5 rounded-full border cursor-pointer transition font-medium"
            style={
              onlyGoodFirst
                ? { backgroundColor: 'var(--teal)', color: '#fff', borderColor: 'var(--teal)' }
                : { backgroundColor: 'var(--surface)', color: 'var(--fg)', borderColor: 'var(--border-strong)' }
            }
          >
            <Sparkles className="w-3.5 h-3.5" />
            <span>只看新手友好</span>
          </button>

          <div
            className="inline-flex rounded-lg border p-0.5"
            style={{ backgroundColor: 'var(--surface-sub)', borderColor: 'var(--border)' }}
          >
            {STATUS_TABS.map(([k, label]) => {
              const active = status === k
              return (
                <button
                  key={k}
                  type="button"
                  onClick={() => onStatusChange(k)}
                  className="px-2.5 py-1 rounded-md cursor-pointer transition text-xs"
                  style={
                    active
                      ? { backgroundColor: 'var(--surface)', color: 'var(--fg)', fontWeight: 600 }
                      : { color: 'var(--fg-muted)' }
                  }
                >
                  {label}
                </button>
              )
            })}
          </div>
        </div>
      </div>

      {/* 卡片列表 */}
      {tasks.length === 0 ? (
        <div
          className="p-8 rounded-xl border text-center text-xs space-y-2"
          style={{ backgroundColor: 'var(--surface)', borderColor: 'var(--border)', color: 'var(--fg-muted)' }}
        >
          <p className="text-sm font-medium" style={{ color: 'var(--fg)' }}>
            当前筛选条件下没有匹配的任务
          </p>
          <p>可以切换“全部赛道”或“全部状态”查看更多任务。</p>
        </div>
      ) : (
        <div className="grid grid-cols-1 md:grid-cols-2 gap-3.5">
          {tasks.map((task) => (
            <article
              key={`${task.repo || 'OH-MY-HITA'}#${task.number}`}
              onClick={() => onOpenTask(task)}
              className="p-4 rounded-xl border cursor-pointer flex flex-col justify-between gap-3 transition hover:shadow-sm"
              style={{
                backgroundColor: 'var(--surface)',
                borderColor: 'var(--border)',
              }}
            >
              <div className="space-y-2">
                <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
                  <div className="flex flex-wrap items-center gap-1.5">
                    <span className="font-mono font-bold" style={{ color: 'var(--accent)' }}>
                      #{task.number}
                    </span>
                    {task.repoShort && task.repo !== 'kajimi16/OH-MY-HITA' && (
                      <span
                        className="px-2 py-0.5 rounded-full border text-xs font-mono"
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
                        className="px-2 py-0.5 rounded-full border text-xs font-medium"
                        style={{
                          backgroundColor: 'var(--adv-bg)',
                          color: 'var(--adv-fg)',
                          borderColor: 'var(--adv-border)',
                        }}
                      >
                        Bug 修复
                      </span>
                    )}
                    <span className="px-2 py-0.5 rounded-full border text-xs" style={difficultyBadgeStyle(task.difficulty)}>
                      {task.difficultyLabel}
                    </span>
                    <span
                      className="px-2 py-0.5 rounded-full border text-xs"
                      style={{
                        backgroundColor: 'var(--surface-sub)',
                        borderColor: 'var(--border)',
                        color: 'var(--fg-muted)',
                      }}
                    >
                      {task.trackLabel}
                    </span>
                  </div>

                  <span className="inline-flex items-center gap-1 text-xs" style={{ color: 'var(--fg-muted)' }}>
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
                className="pt-2.5 border-t flex items-center justify-end gap-2 text-xs"
                style={{ borderColor: 'var(--border)' }}
              >
                <div className="flex items-center gap-2 shrink-0">
                  <button
                    type="button"
                    onClick={(e) => {
                      e.stopPropagation()
                      onCopyPrompt(task)
                    }}
                    className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg border cursor-pointer transition hover:opacity-85"
                    style={{
                      backgroundColor: 'var(--surface-sub)',
                      borderColor: 'var(--border-strong)',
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
                    className="px-3 py-1 rounded-lg font-medium text-white cursor-pointer transition hover:opacity-90"
                    style={{ backgroundColor: 'var(--accent)' }}
                  >
                    {task.status === 'available' ? '去认领 →' : '查看详情 →'}
                  </button>
                </div>
              </div>
            </article>
          ))}
        </div>
      )}
    </section>
  )
}
