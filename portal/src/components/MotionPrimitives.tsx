import type { ReactNode } from 'react'
import { motion } from 'motion/react'

interface RevealProps {
  children: ReactNode
  delay?: number
  className?: string
}

/**
 * 复刻参考站的克制渐显手感：轻微 6px 上浮 + 4px 虚化淡入，平滑不抢眼。
 */
export function Reveal({ children, delay = 0, className = '' }: RevealProps) {
  return (
    <motion.div
      initial={{ opacity: 0, y: 8, filter: 'blur(4px)' }}
      whileInView={{ opacity: 1, y: 0, filter: 'blur(0px)' }}
      viewport={{ once: true, margin: '-48px' }}
      transition={{
        duration: 0.52,
        delay,
        ease: [0.22, 1, 0.36, 1],
      }}
      className={className}
    >
      {children}
    </motion.div>
  )
}

export interface PillTabOption<T extends string> {
  value: T
  label: string
  badge?: string
}

interface SlidingPillTabsProps<T extends string> {
  options: Array<PillTabOption<T>>
  value: T
  onChange: (value: T) => void
  layoutId: string
  className?: string
  size?: 'sm' | 'md'
  wrapOnMobile?: boolean
}

/**
 * 丝滑滑动白色胶囊 Tab（带 layoutId 弹簧过渡）。
 */
export function SlidingPillTabs<T extends string>({
  options,
  value,
  onChange,
  layoutId,
  className = '',
  size = 'md',
  wrapOnMobile = false,
}: SlidingPillTabsProps<T>) {
  return (
    <div
      role="tablist"
      className={`inline-flex items-center p-1 border gap-0.5 max-w-full ${
        wrapOnMobile
          ? 'flex-wrap justify-center rounded-2xl sm:rounded-full sm:flex-nowrap'
          : 'rounded-full overflow-x-auto no-scrollbar'
      } ${className}`}
      style={{
        backgroundColor: 'var(--surface-sub)',
        borderColor: 'var(--border)',
      }}
    >
      {options.map((opt) => {
        const active = opt.value === value
        return (
          <button
            key={opt.value}
            role="tab"
            type="button"
            aria-selected={active}
            onClick={() => onChange(opt.value)}
            className={`relative rounded-full font-medium cursor-pointer transition-colors whitespace-nowrap shrink-0 ${
              size === 'sm' ? 'px-3 py-1.5 text-xs' : 'px-4 py-1.5 text-xs sm:text-sm'
            }`}
            style={{ color: active ? 'var(--fg)' : 'var(--fg-muted)' }}
          >
            {active && (
              <motion.span
                layoutId={layoutId}
                transition={{ type: 'spring', stiffness: 420, damping: 34 }}
                className="absolute inset-0 rounded-full shadow-xs border"
                style={{
                  backgroundColor: 'var(--surface-elevated)',
                  borderColor: 'var(--border)',
                }}
              />
            )}
            <span className="relative z-10 inline-flex items-center gap-1.5">
              <span>{opt.label}</span>
              {opt.badge && (
                <span
                  className="text-[10px] px-1.5 py-0.5 rounded-full font-mono"
                  style={{
                    backgroundColor: active ? 'var(--accent-soft)' : 'transparent',
                    color: active ? 'var(--accent)' : 'var(--fg-muted)',
                  }}
                >
                  {opt.badge}
                </span>
              )}
            </span>
          </button>
        )
      })}
    </div>
  )
}
