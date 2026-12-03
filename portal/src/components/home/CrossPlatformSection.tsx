import { useState } from 'react'
import { Calendar, CheckCircle2, Database, FolderArchive, Smartphone } from 'lucide-react'
import { AnimatePresence, motion } from 'motion/react'
import { Reveal, SlidingPillTabs } from '../MotionPrimitives'
import { DesktopWindowFrame, PhoneFrame } from './DeviceFrames'

type DesktopTab = 'timetable' | 'jar-plugins'
type CourseTone =
  | 'rose'
  | 'sky'
  | 'amber'
  | 'violet'
  | 'emerald'
  | 'peach'
  | 'blue'
  | 'teal'
  | 'lavender'

interface DesktopDayColumn {
  day: string
  date: string
  active?: boolean
  hideOnMobile?: boolean
  morning: { title: string; time: string; room: string; tone: CourseTone }
  afternoon?: { title: string; time: string; room: string; tone: CourseTone }
}

const DESKTOP_DAYS: DesktopDayColumn[] = [
  {
    day: '周一',
    date: '11/30',
    morning: { title: '软件构造实践', time: '08:30', room: 'T2617', tone: 'rose' },
    afternoon: { title: '操作系统', time: '14:00', room: 'L1102', tone: 'sky' },
  },
  {
    day: '周二',
    date: '12/01',
    morning: { title: '线性代数', time: '08:30', room: 'T3402', tone: 'amber' },
    afternoon: { title: '计算机网络', time: '14:00', room: 'T2305', tone: 'violet' },
  },
  {
    day: '周三',
    date: '12/02',
    active: true,
    morning: { title: '机器学习', time: '08:30', room: 'T4201', tone: 'emerald' },
    afternoon: { title: '大学物理 B', time: '14:00', room: 'T3204', tone: 'peach' },
  },
  {
    day: '周四',
    date: '12/03',
    hideOnMobile: true,
    morning: { title: '编译原理', time: '10:25', room: 'T2508', tone: 'blue' },
    afternoon: { title: '操作系统实验', time: '14:00', room: '实验楼302', tone: 'teal' },
  },
  {
    day: '周五',
    date: '12/04',
    hideOnMobile: true,
    morning: { title: '算法设计与分析', time: '08:30', room: 'T3106', tone: 'teal' },
  },
]

function courseTokenStyle(tone: CourseTone) {
  return {
    backgroundColor: `var(--course-${tone}-bg)`,
    color: `var(--course-${tone}-fg)`,
    boxShadow: `inset 0 0 0 1px var(--course-${tone}-ring)`,
  }
}

export function CrossPlatformSection() {
  const [tab, setTab] = useState<DesktopTab>('timetable')

  return (
    <section id="cross-platform" className="py-28 sm:py-36">
      <div className="max-w-6xl mx-auto px-5 sm:px-8">
        <Reveal className="text-center max-w-xl mx-auto space-y-3">
          <h2 className="display-title text-4xl sm:text-[46px] font-bold">
            Compose Desktop
          </h2>
          <p className="text-base sm:text-lg" style={{ color: 'var(--fg-muted)' }}>
            纯 JVM 桌面端，已跑通 Ubuntu 安装包、ICS 导入与本地 JAR 插件。
          </p>
        </Reveal>

        <Reveal delay={0.08} className="mt-9 flex justify-center">
          <SlidingPillTabs
            layoutId="desktop-showcase-tabs"
            value={tab}
            onChange={setTab}
            options={[
              { value: 'timetable', label: '周课表与 ICS' },
              { value: 'jar-plugins', label: '本地 JAR 插件' },
            ]}
          />
        </Reveal>

        {/* Continuity 双端叠层舞台：Desktop 占 10 列，前景 Phone 锚定右下角自然叠层且低于桌面标题栏 */}
        <Reveal delay={0.14} className="mt-14 max-w-6xl mx-auto relative lg:pb-12">
          <div className="grid grid-cols-1 lg:grid-cols-12">
            <DesktopWindowFrame
              title="OH-MY-HITA Desktop"
              badge="JVM 21 · API 1"
              badgeClassName="lg:pr-2"
              className="lg:col-span-10"
            >
              <AnimatePresence mode="wait">
                {tab === 'timetable' ? (
                  <motion.div
                    key="timetable"
                    initial={{ opacity: 0, filter: 'blur(3px)' }}
                    animate={{ opacity: 1, filter: 'blur(0px)' }}
                    exit={{ opacity: 0, filter: 'blur(3px)' }}
                    transition={{ duration: 0.25 }}
                    className="flex flex-col justify-between lg:min-h-[420px]"
                  >
                    <div className="p-5 sm:p-7 grid grid-cols-1 md:grid-cols-12 gap-5 sm:gap-6">
                      {/* 侧边导航栏 */}
                      <div className="md:col-span-3 flex md:flex-col gap-1.5 overflow-x-auto no-scrollbar">
                        {[
                          { label: '本周课表', active: true },
                          { label: '导入 .ics', active: false },
                          { label: 'JAR 插件', active: false },
                          { label: '本地数据', active: false },
                        ].map((item) => (
                          <div
                            key={item.label}
                            className="px-3 py-2 rounded-xl text-xs font-medium whitespace-nowrap shrink-0"
                            style={
                              item.active
                                ? { backgroundColor: 'var(--accent-soft)', color: 'var(--accent)' }
                                : { color: 'var(--fg-muted)' }
                            }
                          >
                            {item.label}
                          </div>
                        ))}
                      </div>

                      {/* 主课表区：上午 + 下午双行饱满构图，移动端展示 3 列不挤压 */}
                      <div className="md:col-span-9 space-y-4 lg:pr-14">
                        <div className="flex items-center justify-between gap-2">
                          <div className="flex items-center gap-2">
                            <Calendar className="w-4 h-4" style={{ color: 'var(--accent)' }} />
                            <span className="text-sm font-semibold">第 14 周 · 2026 秋</span>
                          </div>
                          <span className="text-xs font-mono" style={{ color: 'var(--fg-muted)' }}>
                            timetable.ics
                          </span>
                        </div>

                        <div className="grid grid-cols-3 sm:grid-cols-5 gap-2.5">
                          {DESKTOP_DAYS.map((col) => (
                            <div
                              key={col.day}
                              className={`${col.hideOnMobile ? 'hidden sm:flex' : 'flex'} flex-col gap-2.5`}
                            >
                              <div className="flex items-center justify-center gap-1 text-[11px]">
                                <span
                                  className={col.active ? 'font-semibold' : ''}
                                  style={{ color: col.active ? 'var(--accent)' : 'var(--fg-muted)' }}
                                >
                                  {col.day}
                                </span>
                                <span className="font-mono text-[10px] opacity-65" style={{ color: 'var(--fg-muted)' }}>
                                  {col.date}
                                </span>
                              </div>

                              {/* 上午节次 */}
                              <div
                                className="p-2.5 sm:p-3 rounded-2xl min-h-[104px] flex flex-col justify-between gap-2"
                                style={courseTokenStyle(col.morning.tone)}
                              >
                                <span className="text-[11.5px] font-semibold leading-snug">
                                  {col.morning.title}
                                </span>
                                <div className="text-[10px] font-mono opacity-80 whitespace-nowrap truncate">
                                  {col.morning.time} · {col.morning.room}
                                </div>
                              </div>

                              {/* 下午节次 */}
                              {col.afternoon ? (
                                <div
                                  className="p-2.5 sm:p-3 rounded-2xl min-h-[104px] flex flex-col justify-between gap-2"
                                  style={courseTokenStyle(col.afternoon.tone)}
                                >
                                  <span className="text-[11.5px] font-semibold leading-snug">
                                    {col.afternoon.title}
                                  </span>
                                  <div className="text-[10px] font-mono opacity-80 whitespace-nowrap truncate">
                                    {col.afternoon.time} · {col.afternoon.room}
                                  </div>
                                </div>
                              ) : (
                                <div
                                  className="p-2.5 sm:p-3 rounded-2xl min-h-[104px] border border-dashed flex items-center justify-center text-[10px]"
                                  style={{
                                    borderColor: 'var(--border)',
                                    color: 'var(--fg-muted)',
                                    opacity: 0.65,
                                  }}
                                >
                                  无课
                                </div>
                              )}
                            </div>
                          ))}
                        </div>
                      </div>
                    </div>

                    {/* 底部桌面端状态条 */}
                    <div
                      className="px-5 sm:px-7 py-2.5 border-t flex flex-wrap items-center justify-between gap-2 text-[11px] font-mono"
                      style={{
                        backgroundColor: 'var(--bg-subtle)',
                        borderColor: 'var(--border)',
                        color: 'var(--fg-muted)',
                      }}
                    >
                      <span className="inline-flex items-center gap-1.5">
                        <Database className="w-3 h-3" style={{ color: 'var(--teal)' }} />
                        <span>SQLite · 9 门课程已同步</span>
                      </span>
                      <span className="lg:pr-36">Ubuntu .deb / AppImage · JVM 21</span>
                    </div>
                  </motion.div>
                ) : (
                  <motion.div
                    key="jar-plugins"
                    initial={{ opacity: 0, filter: 'blur(3px)' }}
                    animate={{ opacity: 1, filter: 'blur(0px)' }}
                    exit={{ opacity: 0, filter: 'blur(3px)' }}
                    transition={{ duration: 0.25 }}
                    className="flex flex-col justify-between lg:min-h-[420px]"
                  >
                    <div className="p-5 sm:p-7 space-y-5 lg:pr-20">
                      <div className="flex flex-wrap items-center justify-between gap-2">
                        <div className="flex items-center gap-2">
                          <FolderArchive className="w-4 h-4" style={{ color: 'var(--teal)' }} />
                          <span className="text-sm font-semibold">桌面端 JAR 插件宿主</span>
                        </div>
                        <span className="text-xs font-mono" style={{ color: 'var(--fg-muted)' }}>
                          复用 :plugin-resolver 清单 v2
                        </span>
                      </div>

                      <div className="grid grid-cols-1 sm:grid-cols-2 gap-3.5">
                        {[
                          { name: 'sample-desktop-plugin.jar', desc: '服务注册与逆序回滚示例模板，支持零停机卸载', status: '已激活' },
                          { name: 'ics-timetable-sync.jar', desc: '与 Android 共用领域模型与标准 ICS 双向导入', status: '已验证' },
                          { name: 'Ubuntu .deb / AppImage', desc: '纯 JVM 打包无需 Android SDK，Ubuntu 冒烟通过', status: 'CI 构通' },
                          { name: 'Windows 适配与在线市场', desc: '0.12.0 赛道 B 持续推进中，欢迎社区认领', status: '开发中' },
                        ].map((row) => (
                          <div
                            key={row.name}
                            className="p-4 rounded-2xl border space-y-1.5"
                            style={{
                              backgroundColor: 'var(--surface-sub)',
                              borderColor: 'var(--border)',
                            }}
                          >
                            <div className="flex items-center justify-between gap-2">
                              <span className="text-xs font-mono font-semibold truncate">{row.name}</span>
                              <span className="text-[11px] font-medium shrink-0" style={{ color: 'var(--teal)' }}>
                                {row.status}
                              </span>
                            </div>
                            <p className="text-xs leading-relaxed" style={{ color: 'var(--fg-muted)' }}>
                              {row.desc}
                            </p>
                          </div>
                        ))}
                      </div>
                    </div>

                    <div
                      className="px-5 sm:px-7 py-2.5 border-t flex flex-wrap items-center justify-between gap-2 text-[11px] font-mono"
                      style={{
                        backgroundColor: 'var(--bg-subtle)',
                        borderColor: 'var(--border)',
                        color: 'var(--fg-muted)',
                      }}
                    >
                      <span>2 个 JAR 已挂载 · 逆序回滚保护开启</span>
                      <span className="lg:pr-36">:desktop-kernel · DESKTOP_API 1</span>
                    </div>
                  </motion.div>
                )}
              </AnimatePresence>
            </DesktopWindowFrame>
          </div>

          {/* 前景 Android 同步手机：右下角真实叠层覆盖（顶部位于桌面标题栏下方） */}
          <div className="hidden lg:block lg:absolute lg:-right-2 lg:-bottom-10 z-20">
            <PhoneFrame size="sm">
              <div className="p-4 space-y-2.5 flex-1 flex flex-col">
                <div className="flex items-center justify-between">
                  <span className="inline-flex items-center gap-1.5 text-xs font-semibold">
                    <Smartphone className="w-3.5 h-3.5" style={{ color: 'var(--accent)' }} />
                    Android 互通
                  </span>
                  <CheckCircle2 className="w-3.5 h-3.5" style={{ color: 'var(--teal)' }} />
                </div>
                <div
                  className="p-3 rounded-2xl border text-xs space-y-1"
                  style={{
                    backgroundColor: 'var(--surface-sub)',
                    borderColor: 'var(--border)',
                  }}
                >
                  <div className="font-semibold">timetable.ics 已导出</div>
                  <p className="text-[11px]" style={{ color: 'var(--fg-muted)' }}>
                    电脑端拖入即可同步本周课表
                  </p>
                </div>
                <div className="rounded-2xl p-3" style={courseTokenStyle('blue')}>
                  <div className="text-xs font-semibold">机器学习</div>
                  <div className="text-[10px] font-mono opacity-80 mt-0.5">08:30 · T4201</div>
                </div>
                <div className="rounded-2xl p-3" style={courseTokenStyle('teal')}>
                  <div className="text-xs font-semibold">操作系统实验</div>
                  <div className="text-[10px] font-mono opacity-80 mt-0.5">14:00 · 实验楼302</div>
                </div>
                <div className="rounded-2xl p-3 mt-auto" style={courseTokenStyle('rose')}>
                  <div className="text-xs font-semibold">软件构造实验</div>
                  <div className="text-[10px] font-mono opacity-80 mt-0.5">周日 23:59 截止</div>
                </div>
              </div>
            </PhoneFrame>
          </div>
        </Reveal>
      </div>
    </section>
  )
}
