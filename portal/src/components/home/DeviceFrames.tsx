import type { ReactNode } from 'react'

interface PhoneFrameProps {
  children: ReactNode
  className?: string
  size?: 'sm' | 'md' | 'lg'
}

/**
 * 精致暗钛金属边框手机壳：柔和多层投影 + 真实灵动岛比例 + 无冗余装饰。
 */
export function PhoneFrame({ children, className = '', size = 'lg' }: PhoneFrameProps) {
  const widthClass =
    size === 'sm'
      ? 'w-[244px]'
      : size === 'md'
        ? 'w-[296px] sm:w-[312px]'
        : 'w-[320px] sm:w-[348px]'

  const minHeight = size === 'sm' ? '420px' : size === 'md' ? '548px' : '626px'

  return (
    <div
      className={`relative mx-auto rounded-[2.9rem] p-[10px] select-none ${widthClass} ${className}`}
      style={{
        background: 'linear-gradient(145deg, #2b2b30 0%, #151518 48%, #222227 100%)',
        boxShadow: 'var(--phone-frame-shadow)',
      }}
    >
      {/* 极细内沿高光 */}
      <div
        className="relative overflow-hidden rounded-[2.3rem] flex flex-col"
        style={{
          backgroundColor: 'var(--surface)',
          color: 'var(--fg)',
          minHeight,
          boxShadow: 'inset 0 0 0 1px rgba(255,255,255,0.10)',
        }}
      >
        {/* 顶部状态栏 */}
        <div className="px-6 pt-3 pb-2 flex items-center justify-between text-[11px] font-semibold tracking-tight shrink-0">
          <span>9:41</span>
          <div className="w-[74px] h-[20px] rounded-full bg-[#09090b]" />
          <div className="flex items-center gap-1.5 opacity-80">
            <span className="flex items-end gap-[1.5px] h-2.5">
              <span className="w-[2px] h-1 bg-current rounded-full" />
              <span className="w-[2px] h-1.5 bg-current rounded-full" />
              <span className="w-[2px] h-2 bg-current rounded-full" />
              <span className="w-[2px] h-2.5 bg-current rounded-full" />
            </span>
            <span className="inline-block w-4 h-2.5 rounded-[3px] border border-current p-[1.5px]">
              <span className="block w-full h-full bg-current rounded-[1px]" />
            </span>
          </div>
        </div>

        {/* 屏幕内容区 */}
        <div className="flex-1 flex flex-col min-h-0">{children}</div>

        {/* 底部 Home 指示条 */}
        <div className="pt-1.5 pb-2.5 flex justify-center shrink-0">
          <div className="w-28 h-[4px] rounded-full bg-zinc-400/45" />
        </div>
      </div>
    </div>
  )
}

interface DesktopWindowFrameProps {
  title: string
  badge?: string
  badgeClassName?: string
  children: ReactNode
  className?: string
}

/**
 * 极简桌面端窗口壳（Compose Desktop），轻投影无厚重边框。
 */
export function DesktopWindowFrame({
  title,
  badge,
  badgeClassName = '',
  children,
  className = '',
}: DesktopWindowFrameProps) {
  return (
    <div
      className={`rounded-2xl overflow-hidden border shadow-device ${className}`}
      style={{
        backgroundColor: 'var(--surface-elevated)',
        borderColor: 'var(--border)',
      }}
    >
      <div
        className="h-11 px-4 border-b flex items-center justify-between gap-3"
        style={{
          backgroundColor: 'var(--bg-subtle)',
          borderColor: 'var(--border)',
        }}
      >
        <div className="flex items-center gap-2 min-w-0">
          <span className="w-2.5 h-2.5 rounded-full shrink-0 bg-zinc-300/90 dark:bg-zinc-600/80 ring-1 ring-black/5 dark:ring-white/10" />
          <span className="w-2.5 h-2.5 rounded-full shrink-0 bg-zinc-300/90 dark:bg-zinc-600/80 ring-1 ring-black/5 dark:ring-white/10" />
          <span className="w-2.5 h-2.5 rounded-full shrink-0 bg-zinc-300/90 dark:bg-zinc-600/80 ring-1 ring-black/5 dark:ring-white/10" />
          <span className="ml-2 text-xs font-medium truncate" style={{ color: 'var(--fg-muted)' }}>
            {title}
          </span>
        </div>
        {badge && (
          <span
            className={`text-[10px] sm:text-[11px] font-mono shrink-0 ${badgeClassName}`}
            style={{ color: 'var(--fg-muted)' }}
          >
            {badge}
          </span>
        )}
      </div>
      <div>{children}</div>
    </div>
  )
}
