import type { RouteView } from '../types'
import { BrandMark } from './BrandMark'

interface FooterProps {
  onNavigate: (view: RouteView) => void
}

export function Footer({ onNavigate }: FooterProps) {
  return (
    <footer
      className="border-t py-10 px-5 sm:px-8"
      style={{ borderColor: 'var(--border)', backgroundColor: 'var(--bg)' }}
    >
      <div className="max-w-6xl mx-auto flex flex-col sm:flex-row items-start sm:items-center justify-between gap-6">
        <div className="space-y-2">
          <button
            type="button"
            onClick={() => onNavigate('home')}
            className="flex items-center gap-2.5 cursor-pointer"
          >
            <BrandMark size={22} />
            <span className="font-bold text-sm tracking-tight">OH-MY-HITA</span>
          </button>
          <p className="text-xs" style={{ color: 'var(--fg-muted)' }}>
            哈工大一校三区开源共创微内核课表 · MIT License © Stupid Tree, Kajimi &amp; Contributors
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-x-5 gap-y-2 text-xs" style={{ color: 'var(--fg-muted)' }}>
          <button
            type="button"
            onClick={() => onNavigate('plugins')}
            className="hover:underline cursor-pointer"
          >
            插件生态
          </button>
          <button
            type="button"
            onClick={() => onNavigate('tasks')}
            className="hover:underline cursor-pointer"
          >
            社区任务大厅
          </button>
          <a
            href="https://github.com/kajimi16/OH-MY-HITA"
            target="_blank"
            rel="noreferrer"
            className="hover:underline"
          >
            GitHub 主仓
          </a>
          <a
            href="https://github.com/oh-my-hita/official-plugins"
            target="_blank"
            rel="noreferrer"
            className="hover:underline"
          >
            官方插件 Monorepo
          </a>
          <a
            href="https://github.com/oh-my-hita/registry"
            target="_blank"
            rel="noreferrer"
            className="hover:underline"
          >
            市场 Registry
          </a>
          <a
            href="https://hoa.moe"
            target="_blank"
            rel="noreferrer"
            className="hover:underline"
          >
            HOA 课程资料
          </a>
        </div>
      </div>
    </footer>
  )
}
