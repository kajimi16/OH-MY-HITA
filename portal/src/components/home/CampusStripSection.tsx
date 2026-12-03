import { ArrowUpRight } from 'lucide-react'
import { BrandMark } from '../BrandMark'
import { Reveal } from '../MotionPrimitives'

interface CampusStripSectionProps {
  onGoCampusTasks: () => void
}

/**
 * 与上一节“微内核架构（左文右图）”形成交替节奏：
 * 桌面端左置半透明毛玻璃系统通知横幅，右置“一校三区”标题与入口。
 */
export function CampusStripSection({ onGoCampusTasks }: CampusStripSectionProps) {
  return (
    <section id="campus" className="py-20 sm:py-28">
      <div className="max-w-6xl mx-auto px-5 sm:px-8 grid grid-cols-1 lg:grid-cols-12 gap-10 lg:gap-14 items-center">
        {/* 桌面端在右、移动端在上：一校三区标题与入口 */}
        <Reveal className="lg:col-span-5 lg:order-2 space-y-3">
          <h2 className="display-title text-4xl sm:text-[42px] font-bold">
            一校三区
          </h2>
          <p className="text-base sm:text-lg" style={{ color: 'var(--fg-muted)' }}>
            深圳主线已跑通，本部与威海通过独立插件接入。
          </p>
          <div className="pt-2 flex flex-wrap items-center gap-5 text-sm font-medium">
            <button
              type="button"
              onClick={onGoCampusTasks}
              className="cursor-pointer hover:underline"
              style={{ color: 'var(--accent)' }}
            >
              参与本部 / 威海适配 →
            </button>
            <a
              href="https://hoa.moe"
              target="_blank"
              rel="noreferrer"
              className="inline-flex items-center gap-1 hover:underline"
              style={{ color: 'var(--fg-muted)' }}
            >
              <span>HOA 课程资料</span>
              <ArrowUpRight className="w-3.5 h-3.5" />
            </a>
          </div>
        </Reveal>

        {/* 桌面端在左、移动端在下：高质感 iOS 毛玻璃系统通知条 */}
        <Reveal delay={0.08} className="lg:col-span-7 lg:order-1 flex justify-center lg:justify-start">
          <div className="relative w-full max-w-[520px]">
            {/* 玻璃背后紧致高饱和双色光斑 */}
            <div
              className="pointer-events-none absolute -inset-x-2 inset-y-1.5 rounded-full blur-2xl opacity-75 dark:opacity-50"
              style={{
                background:
                  'radial-gradient(circle at 22% 50%, rgba(37,82,255,0.46), transparent 52%), radial-gradient(circle at 80% 55%, rgba(13,148,136,0.48), transparent 52%)',
              }}
            />

            <button
              type="button"
              onClick={onGoCampusTasks}
              className="relative w-full text-left px-5 py-4 sm:px-6 sm:py-5 rounded-[26px] backdrop-blur-2xl backdrop-saturate-180 flex items-center gap-4 cursor-pointer transition-transform duration-200 hover:-translate-y-0.5"
              style={{
                background:
                  'linear-gradient(135deg, rgba(24,24,28,0.74) 0%, rgba(18,18,22,0.68) 100%)',
                border: '1px solid rgba(255,255,255,0.18)',
                boxShadow:
                  '0 24px 54px -16px rgba(17,17,19,0.28), inset 0 1px 0 rgba(255,255,255,0.22)',
              }}
            >
              <div className="w-12 h-12 rounded-2xl bg-white flex items-center justify-center shrink-0 shadow-xs">
                <BrandMark size={30} />
              </div>

              <div className="flex-1 min-w-0 text-white">
                <div className="flex items-center justify-between gap-2">
                  <span className="text-[15px] font-semibold tracking-tight truncate">
                    OH-MY-HITA · 教务插件热插拔
                  </span>
                  <span className="text-xs text-white/65 shrink-0">刚刚</span>
                </div>
                <p className="text-[13px] sm:text-sm text-white/90 mt-0.5 truncate">
                  深圳校区已真实验证 · 成绩 / 空教室 / 培养方案 / HOA 资料
                </p>
                <p className="text-xs text-white/70 mt-0.5 truncate">
                  本部与威海教务适配器开放共建 · 无需重写宿主
                </p>
              </div>
            </button>
          </div>
        </Reveal>
      </div>
    </section>
  )
}
