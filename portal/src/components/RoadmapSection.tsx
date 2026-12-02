import { ArrowUpRight, Map } from 'lucide-react'
import type { CommunitySnapshot } from '../types'

interface RoadmapSectionProps {
  data: CommunitySnapshot
}

export function RoadmapSection({ data }: RoadmapSectionProps) {
  return (
    <section
      id="roadmap"
      className="p-5 rounded-xl border space-y-4"
      style={{ backgroundColor: 'var(--surface)', borderColor: 'var(--border)' }}
    >
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-2">
          <Map className="w-4 h-4" style={{ color: 'var(--accent)' }} />
          <h2 className="text-base font-semibold">0.12.0+ 社区共创路线图</h2>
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
              className="p-3.5 rounded-lg border space-y-2.5"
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
              <div className="flex items-center gap-2.5 pt-0.5">
                <div className="flex-1 h-1.5 rounded-full overflow-hidden" style={{ backgroundColor: 'var(--border-strong)' }}>
                  <div
                    className="h-full rounded-full transition-all"
                    style={{
                      width: `${Math.max(pct, 4)}%`,
                      backgroundColor: 'var(--teal)',
                    }}
                  />
                </div>
                <span className="text-xs font-mono tabular-nums shrink-0" style={{ color: 'var(--fg-muted)' }}>
                  {stage.done}/{stage.total} ({pct}%)
                </span>
              </div>
            </div>
          )
        })}
      </div>
    </section>
  )
}
