import { useState } from 'react'
import { ArrowRight } from 'lucide-react'
import { AnimatePresence, motion } from 'motion/react'
import type { PluginsSnapshot } from '../../types'
import { Reveal, SlidingPillTabs } from '../MotionPrimitives'

type ScenarioKey = 'timetable' | 'eas' | 'ai' | 'campus'

interface LayerScenario {
  key: ScenarioKey
  label: string
  caption: string
  uiCards: Array<{ title: string; slug: string; accent: string }>
  coreCards: Array<{ title: string; capability: string }>
}

const SCENARIOS: LayerScenario[] = [
  {
    key: 'timetable',
    label: '课表',
    caption: '换外观不动本地数据，所有周表与提醒插件共用同一份课表核心。',
    uiCards: [
      { title: '周课表界面', slug: 'ui-timetable', accent: '#1d4ed8' },
      { title: '上课提醒', slug: 'ui-reminder', accent: '#0d9488' },
      { title: '课表对比与分享', slug: 'ui-compare / ui-share', accent: '#6366f1' },
    ],
    coreCards: [{ title: '课表核心', capability: 'hita.core.timetable · .dex' }],
  },
  {
    key: 'eas',
    label: '教务',
    caption: '成绩、空教室与培养方案由无头核心提供，换校区适配器无需重写界面。',
    uiCards: [
      { title: '成绩分析', slug: 'ui-score', accent: '#1d4ed8' },
      { title: '培养方案', slug: 'ui-training', accent: '#0284c7' },
      { title: '学分统计', slug: 'ui-credit', accent: '#0d9488' },
    ],
    coreCards: [{ title: '教务核心', capability: 'hita.core.eas · .dex' }],
  },
  {
    key: 'ai',
    label: 'AI 助手',
    caption: '按需声明依赖能力，缺哪一项自动安静降级，绝不把宿主拖崩。',
    uiCards: [
      { title: 'AI 助手', slug: 'ui-ai', accent: '#7c3aed' },
      { title: '课程资源检索', slug: 'ui-resource', accent: '#0d9488' },
    ],
    coreCards: [
      { title: '课表核心', capability: 'hita.core.timetable' },
      { title: '教务核心', capability: 'hita.core.eas' },
      { title: '资料核心', capability: 'hita.core.resource' },
    ],
  },
  {
    key: 'campus',
    label: '校园与待办',
    caption: '校园卡、静音仓、图书馆智慧墙与作业导入各自独立，需要就装。',
    uiCards: [
      { title: '校园服务', slug: 'ui-campus', accent: '#0d9488' },
      { title: '待办聚合', slug: 'ui-todo / ui-homework', accent: '#1d4ed8' },
    ],
    coreCards: [
      { title: '校园核心', capability: 'hita.core.campus · .dex' },
      { title: '待办核心', capability: 'hita.core.todo · .dex' },
    ],
  },
]

interface PluginArchitectureSectionProps {
  pluginsData: PluginsSnapshot | null
  onGoPlugins: () => void
}

export function PluginArchitectureSection({
  pluginsData,
  onGoPlugins,
}: PluginArchitectureSectionProps) {
  const [scenario, setScenario] = useState<ScenarioKey>('timetable')
  const current = SCENARIOS.find((s) => s.key === scenario) ?? SCENARIOS[0]

  return (
    <section id="architecture" className="py-28 sm:py-36">
      <div className="max-w-6xl mx-auto px-5 sm:px-8 grid grid-cols-1 lg:grid-cols-12 gap-14 items-center">
        {/* 左栏：极致简洁的特性标题 + 场景胶囊 */}
        <Reveal className="lg:col-span-5 space-y-6">
          <div className="space-y-3">
            <h2 className="display-title text-4xl sm:text-[44px] font-bold">
              微内核架构
            </h2>
            <p className="text-base sm:text-lg" style={{ color: 'var(--fg-muted)' }}>
              {pluginsData?.summary.t1Count ?? 7} 个核心管数据，{pluginsData?.summary.t2Count ?? 25} 个界面管外观。
            </p>
          </div>

          <SlidingPillTabs
            layoutId="arch-scenario-tabs"
            size="sm"
            value={scenario}
            onChange={setScenario}
            options={SCENARIOS.map((s) => ({ value: s.key, label: s.label }))}
          />

          <AnimatePresence mode="wait">
            <motion.p
              key={current.key}
              initial={{ opacity: 0, y: 4 }}
              animate={{ opacity: 1, y: 0 }}
              exit={{ opacity: 0, y: -4 }}
              transition={{ duration: 0.22 }}
              className="text-sm sm:text-[15px] leading-relaxed min-h-[48px]"
              style={{ color: 'var(--fg-muted)' }}
            >
              {current.caption}
            </motion.p>
          </AnimatePresence>

          <button
            type="button"
            onClick={onGoPlugins}
            className="inline-flex items-center gap-1.5 text-sm font-medium cursor-pointer group"
            style={{ color: 'var(--accent)' }}
          >
            <span>查看完整插件清单</span>
            <ArrowRight className="w-4 h-4 transition-transform group-hover:translate-x-0.5" />
          </button>
        </Reveal>

        {/* 右栏：Keynote 风格悬浮双层结构（无外层后台大框，直接漂浮在纯白画布上） */}
        <Reveal delay={0.1} className="lg:col-span-7 relative">
          {/* 柔和背景光晕 */}
          <div
            className="pointer-events-none absolute inset-6 rounded-full blur-3xl opacity-45 dark:opacity-25"
            style={{
              background:
                'radial-gradient(circle at 50% 45%, rgba(29,78,216,0.16), rgba(13,148,136,0.10) 55%, transparent 78%)',
            }}
          />

          <div className="relative space-y-5">
            {/* 顶层：T2 Compose UI 悬浮白卡 */}
            <div
              className="rounded-3xl p-6 shadow-float backdrop-blur-xl space-y-4"
              style={{
                backgroundColor: 'color-mix(in srgb, var(--surface-elevated) 92%, transparent)',
              }}
            >
              <div className="flex items-center justify-between text-xs">
                <span className="font-semibold tracking-tight">T2 · Compose 界面层</span>
                <span className="font-mono" style={{ color: 'var(--fg-muted)' }}>
                  热插拔 .apk
                </span>
              </div>

              <AnimatePresence mode="wait">
                <motion.div
                  key={`ui-${current.key}`}
                  initial={{ opacity: 0, y: 6, filter: 'blur(3px)' }}
                  animate={{ opacity: 1, y: 0, filter: 'blur(0px)' }}
                  exit={{ opacity: 0, y: -4, filter: 'blur(3px)' }}
                  transition={{ duration: 0.25 }}
                  className={`grid gap-3 ${
                    current.uiCards.length === 2 ? 'grid-cols-2' : 'grid-cols-1 sm:grid-cols-3'
                  }`}
                >
                  {current.uiCards.map((card) => (
                    <div
                      key={card.title}
                      className="p-4 rounded-2xl space-y-1.5"
                      style={{ backgroundColor: 'var(--surface-sub)' }}
                    >
                      <span
                        className="inline-block w-2 h-2 rounded-full"
                        style={{ backgroundColor: card.accent }}
                      />
                      <div className="text-sm font-semibold">{card.title}</div>
                      <div className="text-[11px] font-mono truncate" style={{ color: 'var(--fg-muted)' }}>
                        {card.slug}
                      </div>
                    </div>
                  ))}
                </motion.div>
              </AnimatePresence>
            </div>

            {/* 中间极细契约连线 */}
            <div className="flex items-center justify-center gap-3 py-1">
              <span className="h-px flex-1 max-w-[90px]" style={{ backgroundColor: 'var(--border-strong)' }} />
              <span
                className="px-3.5 py-1 rounded-full text-[11px] font-mono"
                style={{
                  backgroundColor: 'var(--surface-sub)',
                  color: 'var(--fg-secondary)',
                }}
              >
                PluginContext · API {pluginsData?.summary.hostApiVersion ?? 15} · 单插件异常回滚
              </span>
              <span className="h-px flex-1 max-w-[90px]" style={{ backgroundColor: 'var(--border-strong)' }} />
            </div>

            {/* 底层：T1 无头核心深色压舱卡 */}
            <div
              className="rounded-3xl p-6 shadow-device space-y-4 text-white"
              style={{
                background: 'linear-gradient(145deg, #18181b 0%, #111827 100%)',
              }}
            >
              <div className="flex items-center justify-between text-xs">
                <span className="font-semibold text-white/95">T1 · 无头核心层</span>
                <span className="font-mono text-white/50">纯逻辑 .dex</span>
              </div>

              <AnimatePresence mode="wait">
                <motion.div
                  key={`core-${current.key}`}
                  initial={{ opacity: 0, y: 6, filter: 'blur(3px)' }}
                  animate={{ opacity: 1, y: 0, filter: 'blur(0px)' }}
                  exit={{ opacity: 0, y: -4, filter: 'blur(3px)' }}
                  transition={{ duration: 0.25 }}
                  className={`grid gap-3 ${
                    current.coreCards.length === 1
                      ? 'grid-cols-1'
                      : current.coreCards.length === 2
                        ? 'grid-cols-2'
                        : 'grid-cols-1 sm:grid-cols-3'
                  }`}
                >
                  {current.coreCards.map((core) => (
                    <div
                      key={core.title}
                      className="p-4 rounded-2xl space-y-1"
                      style={{ backgroundColor: 'rgba(255,255,255,0.07)' }}
                    >
                      <div className="text-sm font-semibold text-white">{core.title}</div>
                      <div className="text-[11px] font-mono text-teal-300/90 truncate">
                        {core.capability}
                      </div>
                    </div>
                  ))}
                </motion.div>
              </AnimatePresence>
            </div>
          </div>
        </Reveal>
      </div>
    </section>
  )
}
