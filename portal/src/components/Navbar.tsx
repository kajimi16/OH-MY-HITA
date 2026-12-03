import { Download, Moon, Sun, Terminal } from 'lucide-react'
import { motion } from 'motion/react'
import type { CommunitySnapshot, RouteView } from '../types'
import { BrandMark } from './BrandMark'
import { SlidingPillTabs } from './MotionPrimitives'

interface NavbarProps {
  view: RouteView
  onNavigate: (view: RouteView) => void
  data: CommunitySnapshot | null
  dark: boolean
  onToggleDark: () => void
  onCopyCli: () => void
}

const NAV_ITEMS: Array<{ key: RouteView; label: string }> = [
  { key: 'home', label: '官网' },
  { key: 'plugins', label: '插件生态' },
  { key: 'tasks', label: '任务大厅' },
]

export function Navbar({
  view,
  onNavigate,
  data,
  dark,
  onToggleDark,
  onCopyCli,
}: NavbarProps) {
  const mirrorUrl =
    data?.latestRelease.mirrorUrl ??
    'https://ani2-ext.kajimi.cc/hita/releases/oh-my-hita-latest.apk'

  return (
    <header
      className="sticky top-0 z-30 border-b backdrop-blur-xl backdrop-saturate-180 transition-colors"
      style={{
        backgroundColor: 'color-mix(in srgb, var(--bg) 92%, transparent)',
        borderColor: 'var(--border)',
      }}
    >
      <div className="max-w-6xl mx-auto px-4 sm:px-8 h-13 md:h-16 flex items-center justify-between gap-3">
        {/* 左：官方七巧板 H Logo + 品牌字标 */}
        <button
          type="button"
          onClick={() => onNavigate('home')}
          className="flex items-center gap-2.5 min-w-0 cursor-pointer group focus:outline-none"
        >
          <BrandMark size={26} className="shrink-0 transition-transform duration-200 group-hover:scale-105" />
          <span className="font-bold text-base tracking-tight truncate">OH-MY-HITA</span>
        </button>

        {/* 中：居中滑动胶囊三视图切换 */}
        <nav
          aria-label="主导航"
          className="hidden md:flex items-center p-1 rounded-full border gap-0.5"
          style={{
            backgroundColor: 'var(--surface-sub)',
            borderColor: 'var(--border)',
          }}
        >
          {NAV_ITEMS.map((item) => {
            const active = view === item.key
            return (
              <button
                key={item.key}
                type="button"
                onClick={() => onNavigate(item.key)}
                className="relative px-4 py-1.5 rounded-full text-xs font-medium cursor-pointer transition-colors focus:outline-none"
                style={{ color: active ? 'var(--fg)' : 'var(--fg-muted)' }}
              >
                {active && (
                  <motion.span
                    layoutId="global-nav-pill"
                    transition={{ type: 'spring', stiffness: 420, damping: 34 }}
                    className="absolute inset-0 rounded-full border shadow-xs"
                    style={{
                      backgroundColor: 'var(--surface-elevated)',
                      borderColor: 'var(--border)',
                    }}
                  />
                )}
                <span className="relative z-10">{item.label}</span>
              </button>
            )
          })}
        </nav>

        {/* 右：快捷动作 + 主题切换 + 吸顶下载 */}
        <div className="flex items-center gap-2 shrink-0 text-xs">
          {view === 'tasks' && (
            <button
              type="button"
              onClick={onCopyCli}
              title="复制终端任务工具命令"
              className="hidden lg:inline-flex items-center gap-1.5 px-3 py-1.5 rounded-full border cursor-pointer transition hover:opacity-85 focus:outline-none"
              style={{
                backgroundColor: 'var(--surface-sub)',
                borderColor: 'var(--border)',
                color: 'var(--fg)',
              }}
            >
              <Terminal className="w-3.5 h-3.5" />
              <span className="font-mono">hita_tasks.py</span>
            </button>
          )}

          <button
            type="button"
            onClick={onToggleDark}
            aria-label="切换浅色或深色主题"
            className="inline-flex items-center justify-center w-9 h-9 rounded-full border cursor-pointer transition hover:opacity-85 focus:outline-none"
            style={{
              backgroundColor: 'var(--surface)',
              borderColor: 'var(--border)',
              color: 'var(--fg)',
            }}
          >
            {dark ? <Sun className="w-4 h-4" /> : <Moon className="w-4 h-4" />}
          </button>

          <a
            href={mirrorUrl}
            target="_blank"
            rel="noreferrer"
            className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-full border font-medium transition hover:opacity-88"
            style={{
              backgroundColor: 'var(--surface)',
              borderColor: 'var(--border-strong)',
              color: 'var(--fg)',
            }}
          >
            <Download className="w-3.5 h-3.5" style={{ color: 'var(--accent)' }} />
            <span className="hidden sm:inline">下载 Android 版</span>
            <span className="sm:hidden">下载</span>
          </a>
        </div>
      </div>

      {/* 移动端三视图快捷栏：复用 SlidingPillTabs 弹簧胶囊 + 高不透明度防穿透 */}
      <div
        className="md:hidden border-t px-4 py-1.5 flex items-center justify-center"
        style={{
          borderColor: 'var(--border)',
          backgroundColor: 'color-mix(in srgb, var(--bg) 96%, transparent)',
        }}
      >
        <SlidingPillTabs
          layoutId="mobile-global-nav-pill"
          size="sm"
          value={view}
          onChange={onNavigate}
          options={NAV_ITEMS.map((item) => ({ value: item.key, label: item.label }))}
        />
      </div>
    </header>
  )
}
