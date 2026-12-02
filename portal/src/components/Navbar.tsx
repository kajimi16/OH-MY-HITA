import { Download, Github, Moon, Sun, Terminal } from 'lucide-react'
import type { CommunitySnapshot } from '../types'

interface NavbarProps {
  data: CommunitySnapshot
  dark: boolean
  onToggleDark: () => void
  onCopyCli: () => void
}

export function Navbar({ data, dark, onToggleDark, onCopyCli }: NavbarProps) {
  return (
    <header
      className="sticky top-0 z-30 border-b backdrop-blur-md"
      style={{
        backgroundColor: 'color-mix(in srgb, var(--surface) 88%, transparent)',
        borderColor: 'var(--border)',
      }}
    >
      <div className="max-w-6xl mx-auto px-4 sm:px-6 h-14 flex items-center justify-between gap-3">
        <div className="flex items-center gap-3 min-w-0">
          <a href="#top" className="flex items-center gap-2.5 min-w-0 group">
            <span
              className="px-2 py-0.5 rounded-md text-xs font-mono font-bold tracking-tight shrink-0"
              style={{
                backgroundColor: 'var(--surface-sub)',
                border: '1px solid var(--border-strong)',
                color: 'var(--accent)',
              }}
            >
              HITA
            </span>
            <span className="font-semibold text-sm sm:text-base truncate">
              OH-MY-HITA 社区任务大厅
            </span>
          </a>
          <nav className="hidden md:flex items-center gap-4 text-xs ml-4" style={{ color: 'var(--fg-muted)' }}>
            <a href="#roadmap" className="hover:underline">路线图</a>
            <a href="#tasks" className="hover:underline">任务领取台</a>
            <a href="#leaderboard" className="hover:underline">贡献者与三仓架构</a>
          </nav>
        </div>

        <div className="flex items-center gap-2 shrink-0 text-xs">
          <button
            type="button"
            onClick={onCopyCli}
            title="复制终端任务工具命令"
            className="hidden sm:inline-flex items-center gap-1.5 px-2.5 py-1.5 rounded-lg border cursor-pointer transition hover:opacity-85"
            style={{
              backgroundColor: 'var(--surface-sub)',
              borderColor: 'var(--border)',
              color: 'var(--fg)',
            }}
          >
            <Terminal className="w-3.5 h-3.5" />
            <span className="font-mono">hita_tasks.py</span>
          </button>

          <button
            type="button"
            onClick={onToggleDark}
            aria-label="切换浅色或深色主题"
            className="inline-flex items-center gap-1.5 px-2.5 py-1.5 rounded-lg border cursor-pointer transition hover:opacity-85"
            style={{
              backgroundColor: 'var(--surface)',
              borderColor: 'var(--border-strong)',
              color: 'var(--fg)',
            }}
          >
            {dark ? <Sun className="w-3.5 h-3.5" /> : <Moon className="w-3.5 h-3.5" />}
            <span className="hidden sm:inline">{dark ? '浅色' : '深色'}</span>
          </button>

          <a
            href={data.latestRelease.url}
            target="_blank"
            rel="noreferrer"
            className="hidden sm:inline-flex items-center gap-1.5 px-2.5 py-1.5 rounded-lg border transition hover:opacity-85"
            style={{
              backgroundColor: 'var(--surface)',
              borderColor: 'var(--border-strong)',
              color: 'var(--fg)',
            }}
          >
            <Github className="w-3.5 h-3.5" />
            <span>{data.latestRelease.tag}</span>
          </a>

          <a
            href={data.latestRelease.mirrorUrl}
            target="_blank"
            rel="noreferrer"
            className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg font-medium text-white transition hover:opacity-90"
            style={{ backgroundColor: 'var(--accent)' }}
          >
            <Download className="w-3.5 h-3.5" />
            <span>国内镜像下载</span>
          </a>
        </div>
      </div>
    </header>
  )
}
