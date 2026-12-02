import { ArrowUpRight, Map } from 'lucide-react'
import type { CommunitySnapshot, TrackKey } from '../types'

interface RoadmapSectionProps {
  data: CommunitySnapshot
  activeTrack: TrackKey | 'all'
  onSelectTrack: (track: TrackKey | 'all') => void
}

export function RoadmapSection({ data, activeTrack, onSelectTrack }: RoadmapSectionProps) {
  return (
    <section
      id="roadmap"
      className="p-5 rounded-xl border space-y-4"
      style={{ backgroundColor: 'var(--surface)', borderColor: 'var(--border)' }}
    >
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <div className="flex items-center gap-2">
            <Map className="w-4 h-4" style={{ color: 'var(--accent)' }} />
            <h2 className="text-base font-semibold">0.12.0+ 社区共创路线图</h2>
          </div>
          <p className="text-xs mt-0.5" style={{ color: 'var(--fg-muted)' }}>
            与 GitHub 置顶路线图 #{data.roadmapIssue.number} 实时同步，点击下方赛道卡片可直接筛选对应任务
          </p>
        </div>

        <a
          href={data.roadmapIssue.url}
          target="_blank"
          rel="noreferrer"
          className="inline-flex items-center gap-1 px-3 py-1.5 rounded-lg border text-xs font-medium transition hover:opacity-85"
          style={{
            backgroundColor: 'var(--surface-sub)',
            borderColor: 'var(--border)',
            color: 'var(--fg)',
          }}
        >
          <span>查看置顶路线图 #{data.roadmapIssue.number}</span>
          <ArrowUpRight className="w-3.5 h-3.5" />
        </a>
      </div>

      {/* 三阶段演进时间线 */}
      <div className="grid grid-cols-1 md:grid-cols-3 gap-3">
        {data.stages.map((stage) => {
          const pct = stage.total > 0 ? Math.round((stage.done / stage.total) * 100) : 0
          return (
            <div
              key={stage.id}
              className="p-3.5 rounded-lg border space-y-2"
              style={{ backgroundColor: 'var(--surface-sub)', borderColor: 'var(--border)' }}
            >
              <div className="flex items-center justify-between gap-2 text-xs">
                <span className="font-mono font-semibold" style={{ color: 'var(--accent)' }}>
                  {stage.tag}
                </span>
                <span
                  className="px-2 py-0.5 rounded-full border text-xs"
                  style={{
                    backgroundColor: 'var(--surface)',
                    borderColor: 'var(--border)',
                    color: 'var(--fg-muted)',
                  }}
                >
                  {stage.status}
                </span>
              </div>
              <div className="font-semibold text-sm">{stage.title}</div>
              <p className="text-xs leading-relaxed" style={{ color: 'var(--fg-muted)' }}>
                {stage.description}
              </p>
              <div className="pt-1">
                <div className="flex justify-between text-xs mb-1" style={{ color: 'var(--fg-muted)' }}>
                  <span>里程碑进度</span>
                  <span className="font-mono tabular-nums">
                    {stage.done}/{stage.total} ({pct}%)
                  </span>
                </div>
                <div className="w-full h-1.5 rounded-full overflow-hidden" style={{ backgroundColor: 'var(--border-strong)' }}>
                  <div
                    className="h-full rounded-full transition-all"
                    style={{
                      width: `${Math.max(pct, 4)}%`,
                      backgroundColor: 'var(--teal)',
                    }}
                  />
                </div>
              </div>
            </div>
          )
        })}
      </div>

      {/* 四条赛道概览（支持点击联动过滤） */}
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3 pt-1">
        {data.tracks.map((tr) => {
          const selected = activeTrack === tr.key
          const pct = tr.total > 0 ? Math.round((tr.done / tr.total) * 100) : 0
          return (
            <button
              key={tr.key}
              type="button"
              onClick={() => onSelectTrack(selected ? 'all' : tr.key)}
              className="text-left p-3.5 rounded-lg border cursor-pointer transition space-y-1.5"
              style={{
                backgroundColor: selected ? 'var(--surface-sub)' : 'var(--surface)',
                borderColor: selected ? 'var(--accent)' : 'var(--border)',
                boxShadow: selected ? '0 0 0 1px var(--accent)' : 'none',
              }}
            >
              <div className="flex items-center justify-between gap-2 text-xs">
                <span className="font-semibold">{tr.name}</span>
                <span className="font-mono font-semibold" style={{ color: 'var(--accent)' }}>
                  {tr.available} 空位
                </span>
              </div>
              <p className="text-xs line-clamp-2" style={{ color: 'var(--fg-muted)' }}>
                {tr.description}
              </p>
              <div className="flex items-center justify-between text-xs pt-1 font-mono" style={{ color: 'var(--fg-muted)' }}>
                <span>共 {tr.total} 项</span>
                <span>{tr.claimed} 开发中 · {pct}%</span>
              </div>
            </button>
          )
        })}
      </div>
    </section>
  )
}
