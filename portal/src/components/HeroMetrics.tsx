import { Bot, BookOpen, ExternalLink, ShieldCheck, Sparkles } from 'lucide-react'
import type { CommunitySnapshot } from '../types'
import { DesktopDownloadCard } from './DesktopDownloadCard'
import { Reveal } from './MotionPrimitives'

interface HeroMetricsProps {
  data: CommunitySnapshot
}

export function HeroMetrics({ data }: HeroMetricsProps) {
  const { metrics, repoUrl, registryUrl } = data

  return (
    <section id="top" className="space-y-8">
      {/* 开放式编辑头：与 #/plugins 视觉语言完全统一 */}
      <Reveal className="flex flex-col lg:flex-row lg:items-end justify-between gap-6">
        <div className="space-y-3 max-w-2xl">
          <div
            className="inline-flex items-center gap-1.5 px-3 py-1 rounded-full border text-xs font-medium"
            style={{
              backgroundColor: 'var(--good-bg)',
              color: 'var(--good-fg)',
              borderColor: 'var(--good-border)',
            }}
          >
            <Sparkles className="w-3.5 h-3.5" />
            <span>欢迎手写 / AI 辅助 / 全 Vibe Coding 贡献</span>
          </div>

          <h1 className="display-title text-3xl sm:text-4xl font-bold">
            开源共创任务大厅
          </h1>
          <p className="text-base" style={{ color: 'var(--fg-muted)' }}>
            从“用课表”到“共创插件生态”——认领一个任务，合并进下一版 Release。
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2 text-xs shrink-0">
          <a
            href={`${repoUrl}/blob/master/AGENTS.md`}
            target="_blank"
            rel="noreferrer"
            className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-full border font-medium transition hover:opacity-85"
            style={{
              backgroundColor: 'var(--surface)',
              borderColor: 'var(--border-strong)',
              color: 'var(--fg)',
            }}
          >
            <Bot className="w-3.5 h-3.5" style={{ color: 'var(--accent)' }} />
            <span>AGENTS.md 宪章</span>
          </a>
          <a
            href={`${repoUrl}/blob/master/CONTRIBUTING.md`}
            target="_blank"
            rel="noreferrer"
            className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-full border font-medium transition hover:opacity-85"
            style={{
              backgroundColor: 'var(--surface-sub)',
              borderColor: 'var(--border)',
              color: 'var(--fg)',
            }}
          >
            <BookOpen className="w-3.5 h-3.5" style={{ color: 'var(--teal)' }} />
            <span>贡献指南</span>
          </a>
          <a
            href={registryUrl}
            target="_blank"
            rel="noreferrer"
            className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-full border font-medium transition hover:opacity-85"
            style={{
              backgroundColor: 'var(--surface-sub)',
              borderColor: 'var(--border)',
              color: 'var(--fg)',
            }}
          >
            <ShieldCheck className="w-3.5 h-3.5" />
            <span>上架 Registry</span>
            <ExternalLink className="w-3 h-3 opacity-60" />
          </a>
        </div>
      </Reveal>

      <Reveal className="grid sm:grid-cols-2 items-start gap-3.5">
        <div className="rounded-2xl border p-4 space-y-2" style={{ borderColor: 'var(--border)', background: 'var(--surface)' }}>
          <h2 className="text-sm font-semibold">Android 下载</h2>
          <a href={data.latestRelease.mirrorUrl} className="text-xs hover:underline" style={{ color: 'var(--accent)' }}>
            下载 APK ↗
          </a>
        </div>
        <DesktopDownloadCard data={data} />
      </Reveal>

      {/* 4 枚干净的 rounded-2xl 核心指标卡 */}
      <Reveal delay={0.06} className="grid grid-cols-2 lg:grid-cols-4 gap-3.5">
        <div
          className="p-5 rounded-2xl border shadow-soft flex flex-col justify-between gap-2"
          style={{ backgroundColor: 'var(--surface)', borderColor: 'var(--border)' }}
        >
          <span className="text-xs font-medium" style={{ color: 'var(--fg-muted)' }}>
            当前可认领
          </span>
          <span className="text-3xl font-bold font-mono tabular-nums tracking-tight" style={{ color: 'var(--accent)' }}>
            {metrics.available}
          </span>
        </div>

        <div
          className="p-5 rounded-2xl border shadow-soft flex flex-col justify-between gap-2"
          style={{ backgroundColor: 'var(--surface)', borderColor: 'var(--border)' }}
        >
          <span className="text-xs font-medium" style={{ color: 'var(--fg-muted)' }}>
            推进中 / 已完成
          </span>
          <span className="text-3xl font-bold font-mono tabular-nums tracking-tight">
            {metrics.claimed}{' '}
            <span className="text-lg font-normal" style={{ color: 'var(--fg-muted)' }}>
              / {metrics.done}
            </span>
          </span>
        </div>

        <div
          className="p-5 rounded-2xl border shadow-soft flex flex-col justify-between gap-2"
          style={{ backgroundColor: 'var(--surface)', borderColor: 'var(--border)' }}
        >
          <span className="text-xs font-medium" style={{ color: 'var(--fg-muted)' }}>
            宿主契约版本
          </span>
          <span className="text-3xl font-bold font-mono tabular-nums tracking-tight">
            API {metrics.hostApiVersion}
          </span>
        </div>

        <div
          className="p-5 rounded-2xl border shadow-soft flex flex-col justify-between gap-2"
          style={{ backgroundColor: 'var(--surface)', borderColor: 'var(--border)' }}
        >
          <span className="text-xs font-medium" style={{ color: 'var(--fg-muted)' }}>
            最新正式版
          </span>
          <span className="text-3xl font-bold font-mono tabular-nums tracking-tight" style={{ color: 'var(--teal)' }}>
            v{data.latestRelease.version}
          </span>
        </div>
      </Reveal>
    </section>
  )
}
