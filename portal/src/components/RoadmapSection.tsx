import { ArrowUpRight, Map } from 'lucide-react'
import type { CommunitySnapshot } from '../types'
import { Reveal } from './MotionPrimitives'

interface RoadmapSectionProps {
  data: CommunitySnapshot
}

export function RoadmapSection({ data }: RoadmapSectionProps) {
  return (
    <Reveal>
      <section id="roadmap" className="space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div className="flex items-center gap-2">
            <Map className="w-4 h-4" style={{ color: 'var(--accent)' }} />
            <h2 className="text-lg font-semibold tracking-tight">社区共创路线图</h2>
          </div>

          <a
            href={data.roadmapIssue.url}
            target="_blank"
            rel="noreferrer"
            className="inline-flex items-center gap-1 px-3.5 py-1.5 rounded-full border text-xs font-medium transition hover:opacity-85"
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

        {/* 三阶段演进时间线（去除外层双套框） */}
        <div className="grid grid-cols-1 md:grid-cols-3 gap-3.5">
          {data.stages.map((stage) => {
            const pct = stage.total > 0 ? Math.round((stage.done / stage.total) * 100) : 0
            return (
              <div
                key={stage.id}
                className="p-5 rounded-2xl border shadow-soft space-y-3"
                style={{ backgroundColor: 'var(--surface)', borderColor: 'var(--border)' }}
              >
                <div className="flex items-center justify-between gap-2 text-xs">
                  <span className="font-mono font-semibold" style={{ color: 'var(--accent)' }}>
                    {stage.tag}
                  </span>
                  <span
                    className="px-2.5 py-0.5 rounded-full border text-[11px]"
                    style={{
                      backgroundColor: 'var(--surface-sub)',
                      borderColor: 'var(--border)',
                      color: 'var(--fg-muted)',
                    }}
                  >
                    {stage.status}
                  </span>
                </div>
                <div className="space-y-1">
                  <div className="font-semibold text-sm">{stage.title}</div>
                  {stage.description && (
                    <p className="text-xs leading-relaxed line-clamp-2" style={{ color: 'var(--fg-muted)' }}>
                      {stage.description}
                    </p>
                  )}
                </div>
                <div className="flex items-center gap-2.5 pt-1">
                  <div
                    className="flex-1 h-1.5 rounded-full overflow-hidden"
                    style={{ backgroundColor: 'var(--surface-sub)' }}
                  >
                    <div
                      className="h-full rounded-full transition-all"
                      style={{
                        width: `${pct}%`,
                        backgroundColor: 'var(--teal)',
                      }}
                    />
                  </div>
                  <span className="text-xs font-mono tabular-nums shrink-0" style={{ color: 'var(--fg-muted)' }}>
                    {stage.total ? `${stage.done}/${stage.total} (${pct}%)` : '暂无任务'}
                  </span>
                </div>
                {stage.tracks && (
                  <ul className="space-y-1.5 text-xs pt-2 border-t" style={{ borderColor: 'var(--border)', color: 'var(--fg-muted)' }}>
                    {stage.tracks.map((track) => (
                      <li key={track.key} className="flex justify-between gap-2">
                        <span>{track.label}</span>
                        <span className="font-mono tabular-nums">{track.done}/{track.total}</span>
                      </li>
                    ))}
                  </ul>
                )}
              </div>
            )
          })}
        </div>
      </section>
    </Reveal>
  )
}
