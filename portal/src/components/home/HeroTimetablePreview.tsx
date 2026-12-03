import { Bot, CalendarDays, CheckSquare, Compass, User } from 'lucide-react'
import { PhoneFrame } from './DeviceFrames'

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

interface CourseBlock {
  day: number
  slot: number
  span?: number
  lines: string[]
  room: string
  tone: CourseTone
}

const SLOTS = [
  { index: 0, start: '1', end: '2', time: '08:30' },
  { index: 1, start: '3', end: '4', time: '10:25' },
  { index: 2, start: '5', end: '6', time: '14:00' },
  { index: 3, start: '7', end: '8', time: '16:00' },
  { index: 4, start: '9', end: '10', time: '18:45' },
]

const DEMO_COURSES: CourseBlock[] = [
  { day: 0, slot: 0, lines: ['软件构造'], room: 'T2617', tone: 'rose' },
  { day: 0, slot: 2, lines: ['操作系统'], room: 'L1102', tone: 'sky' },
  { day: 0, slot: 3, lines: ['英语听说'], room: 'T2104', tone: 'lavender' },
  { day: 1, slot: 0, lines: ['线性代数'], room: 'T3402', tone: 'amber' },
  { day: 1, slot: 1, lines: ['计算网络'], room: 'T2305', tone: 'violet' },
  { day: 1, slot: 3, lines: ['数字逻辑'], room: 'T4108', tone: 'teal' },
  { day: 2, slot: 0, lines: ['机器学习'], room: 'T4201', tone: 'emerald' },
  { day: 2, slot: 2, lines: ['大学物理'], room: 'T3204', tone: 'peach' },
  { day: 2, slot: 4, lines: ['开源导论'], room: 'T5102', tone: 'blue' },
  { day: 3, slot: 1, lines: ['编译原理'], room: 'T2508', tone: 'blue' },
  { day: 3, slot: 2, span: 2, lines: ['操作系统', '课程实验'], room: '实验楼302', tone: 'sky' },
  { day: 4, slot: 0, lines: ['算法设计'], room: 'T3106', tone: 'teal' },
  { day: 4, slot: 2, lines: ['羽毛球'], room: '体育馆', tone: 'lavender' },
  { day: 4, slot: 3, lines: ['信息安全'], room: 'T2409', tone: 'rose' },
]

const DAYS = [
  { label: '一', date: '30', active: false },
  { label: '二', date: '1', active: false },
  { label: '三', date: '2', active: true },
  { label: '四', date: '3', active: false },
  { label: '五', date: '4', active: false },
]

function courseStyle(tone: CourseTone) {
  return {
    backgroundColor: `var(--course-${tone}-bg)`,
    color: `var(--course-${tone}-fg)`,
    boxShadow: `inset 0 0 0 1px var(--course-${tone}-ring)`,
  }
}

export function HeroTimetablePreview() {
  return (
    <div className="relative flex justify-center">
      <PhoneFrame size="lg">
        {/* 顶栏：极致干净，复刻真实原生课表手感 */}
        <div className="px-4 pt-1.5 pb-2 flex items-center justify-between">
          <div className="flex items-baseline gap-1.5">
            <span className="text-[19px] font-bold tracking-tight">第14周</span>
            <span className="text-[11px] font-medium" style={{ color: 'var(--fg-muted)' }}>
              ▾
            </span>
          </div>
          <span
            className="text-[10.5px] font-medium px-2.5 py-0.5 rounded-full"
            style={{
              backgroundColor: 'var(--surface-sub)',
              color: 'var(--fg-secondary)',
            }}
          >
            2026 秋
          </span>
        </div>

        {/* 星期与日期行 */}
        <div className="px-2.5 pb-1.5 grid grid-cols-[26px_repeat(5,minmax(0,1fr))] gap-1 text-center">
          <span className="text-[9px] self-end pb-1 whitespace-nowrap font-medium" style={{ color: 'var(--fg-muted)' }}>
            12月
          </span>
          {DAYS.map((d) => (
            <div key={d.label} className="flex flex-col items-center gap-0.5">
              <span className="text-[9.5px]" style={{ color: 'var(--fg-muted)' }}>
                {d.label}
              </span>
              <span
                className="w-[22px] h-[22px] rounded-full flex items-center justify-center text-[10.5px] font-semibold"
                style={
                  d.active
                    ? { backgroundColor: 'var(--accent)', color: '#ffffff' }
                    : { color: 'var(--fg)' }
                }
              >
                {d.date}
              </span>
            </div>
          ))}
        </div>

        {/* 课表主体：5 节次时间标尺 + 细横线 + 跨节实验块，零 3+1 孤字换行 */}
        <div
          className="relative flex-1 flex flex-col px-2.5 py-1.5 border-t"
          style={{ borderColor: 'var(--border)' }}
        >
          {/* 背景细横线导轨 */}
          <div className="pointer-events-none absolute inset-x-2.5 inset-y-1.5 grid grid-rows-5">
            {SLOTS.map((s) => (
              <div
                key={s.index}
                className={s.index > 0 ? 'border-t' : ''}
                style={{ borderColor: 'var(--border)', opacity: 0.65 }}
              />
            ))}
          </div>

          <div className="relative flex-1 grid grid-cols-[26px_repeat(5,minmax(0,1fr))] grid-rows-5 gap-1">
            {/* 左侧节次与开课时刻 */}
            {SLOTS.map((s) => (
              <div
                key={`slot-${s.index}`}
                style={{ gridColumn: 1, gridRow: s.index + 1, color: 'var(--fg-muted)' }}
                className="flex flex-col justify-center items-center leading-none gap-0.5"
              >
                <span className="text-[9.5px] font-mono font-semibold" style={{ color: 'var(--fg-secondary)' }}>
                  {s.start}
                </span>
                <span className="text-[7.5px] font-mono opacity-65">{s.time}</span>
              </div>
            ))}

            {/* 课程块（支持单双节跨度） */}
            {DEMO_COURSES.map((course) => {
              const span = course.span ?? 1
              return (
                <div
                  key={`${course.day}-${course.slot}`}
                  style={{
                    gridColumn: course.day + 2,
                    gridRow: `${course.slot + 1} / span ${span}`,
                    ...courseStyle(course.tone),
                  }}
                  className="rounded-[10px] px-[3px] sm:px-1.5 py-1.5 flex flex-col justify-between overflow-hidden"
                >
                  <div className="text-[9px] sm:text-[10px] font-semibold leading-[1.2] tracking-[-0.02em]">
                    {course.lines.map((line) => (
                      <div key={line} className="whitespace-nowrap truncate">
                        {line}
                      </div>
                    ))}
                  </div>
                  <div className="space-y-0.5">
                    {span > 1 && (
                      <span className="inline-block text-[7px] sm:text-[7.5px] font-mono px-1 py-0.5 rounded bg-current/10 leading-none whitespace-nowrap">
                        4 节连上
                      </span>
                    )}
                    <div className="text-[8px] opacity-80 font-mono truncate leading-none">
                      {course.room}
                    </div>
                  </div>
                </div>
              )
            })}
          </div>
        </div>

        {/* 悬浮毛玻璃胶囊底栏 */}
        <div className="px-3.5 pt-1.5 pb-1">
          <div
            className="px-2 py-1.5 rounded-full border grid grid-cols-5 text-center backdrop-blur-md shadow-soft"
            style={{
              backgroundColor: 'color-mix(in srgb, var(--surface-elevated) 92%, transparent)',
              borderColor: 'var(--border)',
            }}
          >
            {[
              { icon: CheckSquare, label: '待办', active: false },
              { icon: Compass, label: '今日', active: false },
              { icon: CalendarDays, label: '课表', active: true },
              { icon: Bot, label: '助手', active: false },
              { icon: User, label: '我的', active: false },
            ].map((tab) => {
              const Icon = tab.icon
              return (
                <div
                  key={tab.label}
                  className="py-1 rounded-full flex flex-col items-center gap-0.5"
                  style={
                    tab.active
                      ? { backgroundColor: 'var(--accent-soft)', color: 'var(--accent)' }
                      : { color: 'var(--fg-muted)' }
                  }
                >
                  <Icon className="w-3.5 h-3.5" />
                  <span className="text-[9px] font-medium leading-none">{tab.label}</span>
                </div>
              )
            })}
          </div>
        </div>
      </PhoneFrame>
    </div>
  )
}
