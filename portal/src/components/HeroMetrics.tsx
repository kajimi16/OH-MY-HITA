import { Bot, BookOpen, ShieldCheck, Sparkles } from 'lucide-react'
import type { CommunitySnapshot } from '../types'

interface HeroMetricsProps {
  data: CommunitySnapshot
}

export function HeroMetrics({ data }: HeroMetricsProps) {
  const { metrics, repoUrl, registryUrl } = data
  const updatedTime = data.generatedAt
    ? new Date(data.generatedAt).toLocaleString('zh-CN', { hour12: false })
    : '刚刚'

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
          <div className="flex flex-wrap items-center justify-between gap-2">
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
            <span className="text-xs font-mono" style={{ color: 'var(--fg-muted)' }}>
              快照更新：{updatedTime}
            </span>
          </div>

          <h1 className="text-xl sm:text-2xl font-bold tracking-tight leading-snug">
            从“用课表”到“共创插件生态” —— 认领一个任务，合并进下一版 Release
          </h1>

          <p className="text-xs sm:text-sm leading-relaxed" style={{ color: 'var(--fg-muted)' }}>
            HITA 课表的微内核插件化重构。无需啃完整个仓库：在下方选择带明确验收标准的任务，评论{' '}
            <code className="font-mono font-semibold px-1 py-0.5 rounded" style={{ backgroundColor: 'var(--surface-sub)' }}>
              /认领
            </code>{' '}
            即可锁定；支持纯 JVM 桌面端免 Android SDK 开发，所有 PR 自动过架构边界、ABI 与校园隐私防泄露门禁。
          </p>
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
          className="p-4 rounded-xl border flex flex-col justify-between"
          style={{ backgroundColor: 'var(--surface)', borderColor: 'var(--border)' }}
        >
          <span className="text-xs" style={{ color: 'var(--fg-muted)' }}>当前可认领</span>
          <span className="text-2xl sm:text-3xl font-bold font-mono tabular-nums" style={{ color: 'var(--accent)' }}>
            {metrics.available}
          </span>
          <span className="text-xs" style={{ color: 'var(--fg-muted)' }}>
            含 {metrics.goodFirstAvailable} 个新手友好
          </span>
        </div>

        <div
          className="p-4 rounded-xl border flex flex-col justify-between"
          style={{ backgroundColor: 'var(--surface)', borderColor: 'var(--border)' }}
        >
          <span className="text-xs" style={{ color: 'var(--fg-muted)' }}>推进中 / 已完成</span>
          <span className="text-2xl sm:text-3xl font-bold font-mono tabular-nums">
            {metrics.claimed} <span className="text-base font-normal" style={{ color: 'var(--fg-muted)' }}>/ {metrics.done}</span>
          </span>
          <span className="text-xs" style={{ color: 'var(--fg-muted)' }}>
            共 {metrics.totalTasks} 项结构化任务
          </span>
        </div>

        <div
          className="p-4 rounded-xl border flex flex-col justify-between"
          style={{ backgroundColor: 'var(--surface)', borderColor: 'var(--border)' }}
        >
          <span className="text-xs" style={{ color: 'var(--fg-muted)' }}>宿主契约版本</span>
          <span className="text-2xl sm:text-3xl font-bold font-mono tabular-nums">
            API {metrics.hostApiVersion}
          </span>
          <span className="text-xs" style={{ color: 'var(--fg-muted)' }}>
            桌面 API {metrics.desktopApiVersion} (纯 JVM)
          </span>
        </div>

        <div
          className="p-4 rounded-xl border flex flex-col justify-between"
          style={{ backgroundColor: 'var(--surface)', borderColor: 'var(--border)' }}
        >
          <span className="text-xs" style={{ color: 'var(--fg-muted)' }}>最新正式版</span>
          <span className="text-2xl sm:text-3xl font-bold font-mono tabular-nums" style={{ color: 'var(--teal)' }}>
            {data.latestRelease.version}
          </span>
          <span className="text-xs" style={{ color: 'var(--fg-muted)' }}>
            7天提醒 · 10天防占坑释放
          </span>
        </div>
      </div>
    </section>
  )
}
