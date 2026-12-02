import { Bot, BookOpen, ShieldCheck, Sparkles } from 'lucide-react'
import type { CommunitySnapshot } from '../types'

interface HeroMetricsProps {
  data: CommunitySnapshot
}

export function HeroMetrics({ data }: HeroMetricsProps) {
  const { metrics, repoUrl, registryUrl } = data

  return (
    <section id="top" className="grid grid-cols-1 lg:grid-cols-3 gap-4 items-stretch">
      <div
        className="lg:col-span-2 p-5 sm:p-6 rounded-xl border flex flex-col justify-between gap-4"
        style={{
          backgroundColor: 'var(--surface)',
          borderColor: 'var(--border)',
        }}
      >
        <div className="space-y-3">
          <div className="flex flex-wrap items-center gap-2">
            <span
              className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-full text-xs font-medium border"
              style={{
                backgroundColor: 'var(--good-bg)',
                color: 'var(--good-fg)',
                borderColor: 'var(--good-border)',
              }}
            >
              <Sparkles className="w-3.5 h-3.5" />
              <span>欢迎手写 / AI 辅助 / 全 Vibe Coding 贡献</span>
            </span>
          </div>

          <h1 className="text-xl sm:text-2xl font-bold tracking-tight leading-snug">
            从“用课表”到“共创插件生态” —— 认领一个任务，合并进下一版 Release
          </h1>
        </div>

        <div className="flex flex-wrap items-center gap-2 text-xs">
          <a
            href={`${repoUrl}/blob/master/AGENTS.md`}
            target="_blank"
            rel="noreferrer"
            className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg border transition hover:opacity-85"
            style={{
              backgroundColor: 'var(--surface-sub)',
              borderColor: 'var(--border)',
              color: 'var(--fg)',
            }}
          >
            <Bot className="w-3.5 h-3.5" style={{ color: 'var(--accent)' }} />
            <span>阅读 AGENTS.md 代理宪章</span>
          </a>
          <a
            href={`${repoUrl}/blob/master/CONTRIBUTING.md`}
            target="_blank"
            rel="noreferrer"
            className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg border transition hover:opacity-85"
            style={{
              backgroundColor: 'var(--surface-sub)',
              borderColor: 'var(--border)',
              color: 'var(--fg)',
            }}
          >
            <BookOpen className="w-3.5 h-3.5" style={{ color: 'var(--teal)' }} />
            <span>贡献指南与调试命令</span>
          </a>
          <a
            href={registryUrl}
            target="_blank"
            rel="noreferrer"
            className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg border transition hover:opacity-85"
            style={{
              backgroundColor: 'var(--surface-sub)',
              borderColor: 'var(--border)',
              color: 'var(--fg)',
            }}
          >
            <ShieldCheck className="w-3.5 h-3.5" />
            <span>独立插件上架 registry</span>
          </a>
        </div>
      </div>

      <div className="grid grid-cols-2 gap-3">
        <div
          className="p-4 rounded-xl border flex flex-col justify-center gap-1.5"
          style={{ backgroundColor: 'var(--surface)', borderColor: 'var(--border)' }}
        >
          <span className="text-xs" style={{ color: 'var(--fg-muted)' }}>当前可认领</span>
          <span className="text-2xl sm:text-3xl font-bold font-mono tabular-nums" style={{ color: 'var(--accent)' }}>
            {metrics.available}
          </span>
        </div>

        <div
          className="p-4 rounded-xl border flex flex-col justify-center gap-1.5"
          style={{ backgroundColor: 'var(--surface)', borderColor: 'var(--border)' }}
        >
          <span className="text-xs" style={{ color: 'var(--fg-muted)' }}>推进中 / 已完成</span>
          <span className="text-2xl sm:text-3xl font-bold font-mono tabular-nums">
            {metrics.claimed} <span className="text-base font-normal" style={{ color: 'var(--fg-muted)' }}>/ {metrics.done}</span>
          </span>
        </div>

        <div
          className="p-4 rounded-xl border flex flex-col justify-center gap-1.5"
          style={{ backgroundColor: 'var(--surface)', borderColor: 'var(--border)' }}
        >
          <span className="text-xs" style={{ color: 'var(--fg-muted)' }}>宿主契约版本</span>
          <span className="text-2xl sm:text-3xl font-bold font-mono tabular-nums">
            API {metrics.hostApiVersion}
          </span>
        </div>

        <div
          className="p-4 rounded-xl border flex flex-col justify-center gap-1.5"
          style={{ backgroundColor: 'var(--surface)', borderColor: 'var(--border)' }}
        >
          <span className="text-xs" style={{ color: 'var(--fg-muted)' }}>最新正式版</span>
          <span className="text-2xl sm:text-3xl font-bold font-mono tabular-nums" style={{ color: 'var(--teal)' }}>
            {data.latestRelease.version}
          </span>
        </div>
      </div>
    </section>
  )
}
