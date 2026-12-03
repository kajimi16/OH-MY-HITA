import { useMemo, useState } from 'react'
import {
  ArrowRight,
  Bot,
  BookOpen,
  CalendarDays,
  Check,
  CheckCircle2,
  Clock,
  CreditCard,
  MapPin,
  PackageOpen,
  Palette,
  Sparkles,
} from 'lucide-react'
import { AnimatePresence, motion } from 'motion/react'
import type { PluginsSnapshot } from '../../types'
import { Reveal, SlidingPillTabs } from '../MotionPrimitives'
import { PhoneFrame } from './DeviceFrames'

type PresetDemoId =
  | 'hita-android-3.3.1'
  | 'hita-android-3.1.2'
  | 'hita-cute-1.6.0'
  | 'hita-l-1.5.3'
  | 'hita-lite-2.0'
  | 'hita-replica-cakeni'
  | 'empty-shell'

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
  | 'slate'

interface PresetStageConfig {
  id: PresetDemoId
  tabLabel: string
  headerTitle: string
  subtitle: string
  accentVar: string
  swatches: string[]
  tabs: string[]
  activeTabIndex: number
  leftCardTitle: string
  leftCardMeta: string
  rightCardTitle: string
  rightCardChips: string[]
}

const PRESET_STAGES: PresetStageConfig[] = [
  {
    id: 'hita-android-3.3.1',
    tabLabel: 'HITA 3.3.1',
    headerTitle: '今日 · 第14周',
    subtitle: '课表、教务、AI 写操作确认与校园服务全套配齐。',
    accentVar: 'var(--preset-blue)',
    swatches: ['#1d4ed8', '#0d9488', '#6366f1', '#0ea5e9'],
    tabs: ['待办', '今日', '时间表', '助手', '资讯', '更多'],
    activeTabIndex: 1,
    leftCardTitle: 'AI 写操作确认',
    leftCardMeta: '直接提问课表、成绩与空教室，写入前二次确认',
    rightCardTitle: '已自动装配',
    rightCardChips: ['timetable-core', 'eas-core', 'ui-ai', 'ui-campus', 'ui-todo'],
  },
  {
    id: 'hita-android-3.1.2',
    tabLabel: 'HITA 3.1.2',
    headerTitle: '今日时间轴',
    subtitle: '经典 HITA_Android v3.1.2 稳定主线，完整保留 6 底栏结构。',
    accentVar: 'var(--preset-indigo)',
    swatches: ['#4338ca', '#1d4ed8', '#0d9488', '#64748b'],
    tabs: ['待办', '今日', '时间表', '助手', '资讯', '更多'],
    activeTabIndex: 2,
    leftCardTitle: '经典 3.1.2 主线',
    leftCardMeta: '复刻原版日常操作流，稳定覆盖教务与学分查询',
    rightCardTitle: '已自动装配',
    rightCardChips: ['timetable-core', 'eas-core', 'ui-score', 'ui-credit', 'ui-news'],
  },
  {
    id: 'hita-cute-1.6.0',
    tabLabel: 'HITA CUTE',
    headerTitle: 'HITA CUTE',
    subtitle: '20 套主题色、6 组柔和课表配色与自定义壁纸。',
    accentVar: 'var(--preset-pink)',
    swatches: ['#ec4899', '#fb923c', '#f59e0b', '#a855f7'],
    tabs: ['课表', '教务', '资源', '社区', '我的'],
    activeTabIndex: 0,
    leftCardTitle: '20 套主题配色',
    leftCardMeta: '支持自定义课表背景图与 6 组柔和卡片色板',
    rightCardTitle: '已自动装配',
    rightCardChips: ['timetable-core', 'eas-core', 'resource-core', 'theta-core', 'ui-timetable'],
  },
  {
    id: 'hita-l-1.5.3',
    tabLabel: 'HITA-L',
    headerTitle: 'HITA-L 1.5.3',
    subtitle: '轻盈基础预设：课表、教务、课程资源与社区话题一站聚合。',
    accentVar: 'var(--preset-violet)',
    swatches: ['#6d28d9', '#4f46e5', '#0ea5e9', '#10b981'],
    tabs: ['课表', '教务', '资源', '社区', '我的'],
    activeTabIndex: 2,
    leftCardTitle: '基础全能骨架',
    leftCardMeta: '5 T1 + 5 T2 黄金配比，内置资源与社区入口',
    rightCardTitle: '已自动装配',
    rightCardChips: ['timetable-core', 'eas-core', 'resource-core', 'user-core', 'theta-core'],
  },
  {
    id: 'hita-lite-2.0',
    tabLabel: 'HITA-Lite',
    headerTitle: 'HITA-Lite',
    subtitle: '经典三页极速独立 Shell，只用 3 个核心 .dex 即可运行。',
    accentVar: 'var(--preset-teal)',
    swatches: ['#0d9488', '#14b8a6', '#3b82f6', '#71717a'],
    tabs: ['今日', '周表', '教务'],
    activeTabIndex: 0,
    leftCardTitle: '极致轻快 Shell',
    leftCardMeta: '仅需 3 个核心 .dex，冷启与滑屏无多余负担',
    rightCardTitle: '已自动装配',
    rightCardChips: ['timetable-core', 'eas-core', 'user-core', 'shell:hita-lite'],
  },
  {
    id: 'hita-replica-cakeni',
    tabLabel: '晴课表',
    headerTitle: '晴课表 · 第14周',
    subtitle: 'cakeni 极简四底栏 Compose Shell，底层复用 HITA 教务数据。',
    accentVar: 'var(--preset-sky)',
    swatches: ['#0284c7', '#10b981', '#38bdf8', '#64748b'],
    tabs: ['课表', '待办', '导入', '设置'],
    activeTabIndex: 0,
    leftCardTitle: 'cakeni 极简壳',
    leftCardMeta: 'Compose 重写外观 · 数据与 HITA 服务完全互通',
    rightCardTitle: '已自动装配',
    rightCardChips: ['timetable-core', 'todo-core', 'eas-core', 'shell:cakeni'],
  },
  {
    id: 'empty-shell',
    tabLabel: '纯净空壳',
    headerTitle: '插件市场',
    subtitle: '刚装好时零冗余功能，喜欢哪套去市场点一下就换。',
    accentVar: 'var(--preset-zinc)',
    swatches: ['#18181b', '#52525b', '#a1a1aa', '#1d4ed8'],
    tabs: ['市场', '设置'],
    activeTabIndex: 0,
    leftCardTitle: '无损互切',
    leftCardMeta: '缺失自动补装，旧插件安静停用不丢数据',
    rightCardTitle: '微内核就绪',
    rightCardChips: ['HITA_API_VERSION = 15', '0 预装业务'],
  },
]

function courseTokenStyle(tone: CourseTone) {
  return {
    backgroundColor: `var(--course-${tone}-bg)`,
    color: `var(--course-${tone}-fg)`,
    boxShadow: `inset 0 0 0 1px var(--course-${tone}-ring)`,
  }
}

function PresetScreenCanvas({
  stage,
  onSelectPreset,
}: {
  stage: PresetStageConfig
  onSelectPreset: (id: PresetDemoId) => void
}) {
  if (stage.id === 'hita-android-3.3.1') {
    return (
      <div className="space-y-2.5 flex-1 flex flex-col">
        {/* AI 写操作确认卡 */}
        <div
          className="rounded-2xl p-3 border space-y-2"
          style={{
            backgroundColor: `color-mix(in srgb, ${stage.accentVar} 10%, var(--surface-sub))`,
            borderColor: `color-mix(in srgb, ${stage.accentVar} 28%, var(--border))`,
          }}
        >
          <div className="flex items-center justify-between gap-2">
            <span className="inline-flex items-center gap-1.5 text-[11px] font-semibold" style={{ color: stage.accentVar }}>
              <Bot className="w-3.5 h-3.5" />
              <span>AI 助手 · 待确认操作</span>
            </span>
            <span className="text-[9.5px] font-mono" style={{ color: 'var(--fg-muted)' }}>
              v3.3.1
            </span>
          </div>
          <p className="text-[11px] leading-snug" style={{ color: 'var(--fg-secondary)' }}>
            将「软件构造实验报告」写入待办，截止周日 23:59？
          </p>
          <div className="flex items-center gap-1.5 pt-0.5">
            <span
              className="px-2.5 py-1 rounded-full text-[10px] font-medium text-white"
              style={{ backgroundColor: 'var(--accent)' }}
            >
              确认写入
            </span>
            <span
              className="px-2.5 py-1 rounded-full text-[10px] font-medium border"
              style={{
                backgroundColor: 'var(--surface)',
                borderColor: 'var(--border)',
                color: 'var(--fg-muted)',
              }}
            >
              取消
            </span>
          </div>
        </div>

        {/* 今日课程 */}
        <div className="space-y-2">
          {[
            { tone: 'blue' as const, title: '机器学习', room: 'T4201 · 08:30–10:15', tag: '进行中' },
            { tone: 'teal' as const, title: '软件构造实践', room: 'T2617 · 10:25–12:10', tag: '下节' },
            { tone: 'violet' as const, title: '操作系统实验', room: 'L1102 · 14:00–17:45', tag: '4节' },
          ].map((item) => (
            <div
              key={item.title}
              className="rounded-xl px-3 py-2.5 flex items-center justify-between"
              style={courseTokenStyle(item.tone)}
            >
              <div>
                <div className="text-[11.5px] font-semibold leading-tight">{item.title}</div>
                <div className="text-[9.5px] font-mono opacity-80 mt-0.5">{item.room}</div>
              </div>
              <span className="text-[9px] font-medium px-2 py-0.5 rounded-full bg-current/10">
                {item.tag}
              </span>
            </div>
          ))}
        </div>

        {/* 校园服务快捷栏 */}
        <div className="mt-auto pt-1 grid grid-cols-3 gap-1.5">
          {[
            { icon: CreditCard, label: '校园卡', val: '¥ 86.4' },
            { icon: MapPin, label: '空教室', val: 'T3 · 12间' },
            { icon: Clock, label: '静音仓', val: '可预约' },
          ].map((s) => {
            const Icon = s.icon
            return (
              <div
                key={s.label}
                className="rounded-xl p-2 border text-center space-y-0.5"
                style={{ backgroundColor: 'var(--surface-sub)', borderColor: 'var(--border)' }}
              >
                <Icon className="w-3 h-3 mx-auto" style={{ color: stage.accentVar }} />
                <div className="text-[9.5px] font-medium">{s.label}</div>
                <div className="text-[8.5px] font-mono" style={{ color: 'var(--fg-muted)' }}>
                  {s.val}
                </div>
              </div>
            )
          })}
        </div>
      </div>
    )
  }

  if (stage.id === 'hita-android-3.1.2') {
    return (
      <div className="space-y-2.5 flex-1 flex flex-col">
        {/* 学期进度条 */}
        <div
          className="rounded-2xl p-3 border space-y-2"
          style={{ backgroundColor: 'var(--surface-sub)', borderColor: 'var(--border)' }}
        >
          <div className="flex items-center justify-between text-[11px]">
            <span className="font-semibold">第 14 周 · 周三</span>
            <span className="font-mono text-[10px]" style={{ color: stage.accentVar }}>
              78% 学期进度
            </span>
          </div>
          <div className="h-1.5 rounded-full overflow-hidden" style={{ backgroundColor: 'var(--border)' }}>
            <div className="h-full w-[78%] rounded-full" style={{ backgroundColor: stage.accentVar }} />
          </div>
        </div>

        {/* 经典时间轴课程 */}
        <div className="space-y-2">
          {[
            { tone: 'blue' as const, title: '编译原理', room: 'T2508 · 08:30', meta: '第 1-2 节' },
            { tone: 'emerald' as const, title: '大学物理 B', room: 'T3204 · 10:25', meta: '第 3-4 节' },
            { tone: 'amber' as const, title: '线性代数', room: 'T3402 · 14:00', meta: '第 5-6 节' },
          ].map((c) => (
            <div
              key={c.title}
              className="rounded-xl px-3 py-2.5 flex items-center justify-between"
              style={courseTokenStyle(c.tone)}
            >
              <div>
                <div className="text-[11.5px] font-semibold">{c.title}</div>
                <div className="text-[9.5px] font-mono opacity-80 mt-0.5">{c.room}</div>
              </div>
              <span className="text-[9px] font-mono opacity-80">{c.meta}</span>
            </div>
          ))}
        </div>

        {/* 经典教务小卡 */}
        <div
          className="mt-auto rounded-2xl p-3 border flex items-center justify-between"
          style={{ backgroundColor: 'var(--surface-sub)', borderColor: 'var(--border)' }}
        >
          <div>
            <div className="text-[11px] font-semibold">教务与学分概览</div>
            <div className="text-[9.5px] mt-0.5" style={{ color: 'var(--fg-muted)' }}>
              本学期已选 24.5 学分 · 2 门期末待考
            </div>
          </div>
          <span
            className="text-[10px] font-mono font-semibold px-2 py-0.5 rounded-full"
            style={{
              backgroundColor: `color-mix(in srgb, ${stage.accentVar} 16%, transparent)`,
              color: stage.accentVar,
            }}
          >
            成绩单
          </span>
        </div>
      </div>
    )
  }

  if (stage.id === 'hita-cute-1.6.0') {
    return (
      <div className="space-y-2.5 flex-1 flex flex-col">
        {/* 柔和渐变头 + 主题色盘 */}
        <div
          className="rounded-2xl p-3 border space-y-2"
          style={{
            background: `linear-gradient(135deg, color-mix(in srgb, ${stage.accentVar} 16%, var(--surface-sub)), color-mix(in srgb, var(--preset-amber, #f59e0b) 10%, var(--surface-sub)))`,
            borderColor: `color-mix(in srgb, ${stage.accentVar} 26%, var(--border))`,
          }}
        >
          <div className="flex items-center justify-between">
            <span className="inline-flex items-center gap-1 text-[11px] font-semibold" style={{ color: stage.accentVar }}>
              <Palette className="w-3.5 h-3.5" />
              <span>20 套主题色 · 樱花粉</span>
            </span>
            <span className="text-[9px] font-mono" style={{ color: 'var(--fg-muted)' }}>
              壁纸已开启
            </span>
          </div>
          <div className="flex items-center gap-1.5">
            {['#ec4899', '#fb7185', '#fb923c', '#f59e0b', '#a855f7', '#38bdf8', '#34d399'].map((hex, i) => (
              <span
                key={hex}
                className="w-4 h-4 rounded-full flex items-center justify-center"
                style={{
                  backgroundColor: hex,
                  boxShadow: i === 0 ? '0 0 0 2px var(--surface), 0 0 0 3.5px #ec4899' : undefined,
                }}
              >
                {i === 0 && <Check className="w-2.5 h-2.5 text-white" />}
              </span>
            ))}
          </div>
        </div>

        {/* 圆润双列迷你课表网格 */}
        <div className="grid grid-cols-2 gap-2">
          {[
            { tone: 'rose' as const, title: '离散数学', room: 'T3301 · 08:30' },
            { tone: 'peach' as const, title: '交互设计', room: 'T5204 · 10:25' },
            { tone: 'amber' as const, title: '大学英语', room: 'T2108 · 14:00' },
            { tone: 'lavender' as const, title: '色彩构成', room: 'A204 · 16:00' },
          ].map((c) => (
            <div
              key={c.title}
              className="rounded-2xl p-2.5 space-y-1.5"
              style={courseTokenStyle(c.tone)}
            >
              <div className="text-[11px] font-semibold">{c.title}</div>
              <div className="text-[9px] font-mono opacity-80">{c.room}</div>
            </div>
          ))}
        </div>

        {/* 课表卡片圆角与透明度微调预览 */}
        <div
          className="mt-auto rounded-2xl p-2.5 border flex items-center justify-between text-[10px]"
          style={{ backgroundColor: 'var(--surface-sub)', borderColor: 'var(--border)' }}
        >
          <span style={{ color: 'var(--fg-secondary)' }}>6 组柔和色板 · 卡片半透明</span>
          <span className="font-mono font-semibold" style={{ color: stage.accentVar }}>
            88%
          </span>
        </div>
      </div>
    )
  }

  if (stage.id === 'hita-l-1.5.3') {
    return (
      <div className="space-y-2.5 flex-1 flex flex-col">
        <div className="space-y-2">
          {[
            { tone: 'violet' as const, title: '计算机网络', room: 'T2305 · 08:30–10:15' },
            { tone: 'sky' as const, title: '数据库系统', room: 'T4102 · 10:25–12:10' },
            { tone: 'emerald' as const, title: '软件工程导论', room: 'T3308 · 14:00–15:45' },
          ].map((c) => (
            <div
              key={c.title}
              className="rounded-xl px-3 py-2.5 flex items-center justify-between"
              style={courseTokenStyle(c.tone)}
            >
              <div>
                <div className="text-[11.5px] font-semibold">{c.title}</div>
                <div className="text-[9.5px] font-mono opacity-80 mt-0.5">{c.room}</div>
              </div>
              <span className="w-1 h-6 rounded-full bg-current opacity-30" />
            </div>
          ))}
        </div>

        {/* 资源与社区双卡 */}
        <div className="mt-auto grid grid-cols-2 gap-2">
          <div
            className="rounded-2xl p-3 border space-y-1"
            style={{ backgroundColor: 'var(--surface-sub)', borderColor: 'var(--border)' }}
          >
            <BookOpen className="w-3.5 h-3.5" style={{ color: stage.accentVar }} />
            <div className="text-[11px] font-semibold">课程资源</div>
            <div className="text-[9.5px] leading-snug" style={{ color: 'var(--fg-muted)' }}>
              教师主页与 HOA 历年资料
            </div>
          </div>
          <div
            className="rounded-2xl p-3 border space-y-1"
            style={{ backgroundColor: 'var(--surface-sub)', borderColor: 'var(--border)' }}
          >
            <Sparkles className="w-3.5 h-3.5" style={{ color: 'var(--teal)' }} />
            <div className="text-[11px] font-semibold">社区话题</div>
            <div className="text-[9.5px] leading-snug" style={{ color: 'var(--fg-muted)' }}>
              选课心得与实验避坑讨论
            </div>
          </div>
        </div>
      </div>
    )
  }

  if (stage.id === 'hita-lite-2.0') {
    return (
      <div className="space-y-2.5 flex-1 flex flex-col">
        {/* 下一节课倒计时大卡 */}
        <div
          className="rounded-2xl p-3.5 border space-y-1.5"
          style={{
            backgroundColor: `color-mix(in srgb, ${stage.accentVar} 12%, var(--surface-sub))`,
            borderColor: `color-mix(in srgb, ${stage.accentVar} 28%, var(--border))`,
          }}
        >
          <div className="flex items-center justify-between text-[10px]">
            <span className="font-medium" style={{ color: stage.accentVar }}>
              下一节课 · 18 分钟后
            </span>
            <span className="font-mono" style={{ color: 'var(--fg-muted)' }}>
              3 .dex
            </span>
          </div>
          <div className="text-sm font-bold tracking-tight">信号与系统</div>
          <div className="text-[10.5px] font-mono" style={{ color: 'var(--fg-secondary)' }}>
            10:25–12:10 · T3102 教室
          </div>
        </div>

        {/* 极简两行课程 */}
        <div className="space-y-2">
          {[
            { tone: 'teal' as const, title: '模拟电子技术', room: 'T2406 · 14:00' },
            { tone: 'blue' as const, title: '复变函数与积分变换', room: 'T3108 · 16:00' },
          ].map((c) => (
            <div
              key={c.title}
              className="rounded-xl px-3 py-2.5 flex items-center justify-between"
              style={courseTokenStyle(c.tone)}
            >
              <div>
                <div className="text-[11.5px] font-semibold">{c.title}</div>
                <div className="text-[9.5px] font-mono opacity-80 mt-0.5">{c.room}</div>
              </div>
              <CalendarDays className="w-3.5 h-3.5 opacity-60" />
            </div>
          ))}
        </div>

        {/* 轻量教务快捷行 */}
        <div className="mt-auto grid grid-cols-2 gap-2">
          <div
            className="rounded-xl p-2.5 border"
            style={{ backgroundColor: 'var(--surface-sub)', borderColor: 'var(--border)' }}
          >
            <div className="text-[9.5px]" style={{ color: 'var(--fg-muted)' }}>
              已修平均学分绩
            </div>
            <div className="text-sm font-bold font-mono mt-0.5" style={{ color: stage.accentVar }}>
              91.4
            </div>
          </div>
          <div
            className="rounded-xl p-2.5 border"
            style={{ backgroundColor: 'var(--surface-sub)', borderColor: 'var(--border)' }}
          >
            <div className="text-[9.5px]" style={{ color: 'var(--fg-muted)' }}>
              最近考试倒计时
            </div>
            <div className="text-sm font-bold font-mono mt-0.5">
              12 天
            </div>
          </div>
        </div>
      </div>
    )
  }

  if (stage.id === 'hita-replica-cakeni') {
    return (
      <div className="space-y-2.5 flex-1 flex flex-col">
        {/* 迷你四天周格 */}
        <div className="grid grid-cols-4 gap-1.5 text-center">
          {[
            { d: '一', items: [{ t: '数据结构', tone: 'sky' as const }, { t: '概率论', tone: 'emerald' as const }] },
            { d: '二', items: [{ t: '高数下', tone: 'amber' as const }] },
            { d: '三', items: [{ t: '离散数学', tone: 'violet' as const }, { t: '体育课', tone: 'teal' as const }] },
            { d: '四', items: [{ t: '系统编程', tone: 'blue' as const }] },
          ].map((col, idx) => (
            <div key={col.d} className="space-y-1.5">
              <div
                className="text-[9.5px] font-semibold py-0.5 rounded-full"
                style={
                  idx === 2
                    ? { backgroundColor: stage.accentVar, color: '#ffffff' }
                    : { color: 'var(--fg-muted)' }
                }
              >
                周{col.d}
              </div>
              <div className="space-y-1.5">
                {col.items.map((it) => (
                  <div
                    key={it.t}
                    className="rounded-xl px-1 py-2 text-[9.5px] font-semibold leading-tight"
                    style={courseTokenStyle(it.tone)}
                  >
                    {it.t}
                  </div>
                ))}
              </div>
            </div>
          ))}
        </div>

        {/* 近期待办清单 */}
        <div
          className="mt-auto rounded-2xl p-3 border space-y-2"
          style={{ backgroundColor: 'var(--surface-sub)', borderColor: 'var(--border)' }}
        >
          <div className="flex items-center justify-between text-[10.5px] font-semibold">
            <span>近期待办 · cakeni</span>
            <span className="font-mono text-[9.5px]" style={{ color: stage.accentVar }}>
              2 项未完成
            </span>
          </div>
          {[
            { title: '数据结构 Lab 4 提交', due: '今晚 23:59', done: false },
            { title: '概率论第 7 章作业', due: '周五 18:00', done: false },
            { title: '教务课表自动同步', due: '已完成', done: true },
          ].map((todo) => (
            <div key={todo.title} className="flex items-center justify-between gap-2 text-[10px]">
              <span className="inline-flex items-center gap-1.5 truncate">
                <CheckCircle2
                  className="w-3 h-3 shrink-0"
                  style={{ color: todo.done ? 'var(--teal)' : 'var(--fg-muted)' }}
                />
                <span className={todo.done ? 'line-through opacity-60 truncate' : 'truncate'}>
                  {todo.title}
                </span>
              </span>
              <span className="font-mono text-[9px] shrink-0" style={{ color: 'var(--fg-muted)' }}>
                {todo.due}
              </span>
            </div>
          ))}
        </div>
      </div>
    )
  }

  // empty-shell: 干净空壳 + 一键选包市场预览
  return (
    <div className="space-y-3 flex-1 flex flex-col">
      <div
        className="rounded-2xl p-4 border text-center space-y-2"
        style={{ backgroundColor: 'var(--surface-sub)', borderColor: 'var(--border)' }}
      >
        <PackageOpen className="w-6 h-6 mx-auto opacity-65" style={{ color: 'var(--accent)' }} />
        <div className="text-xs font-semibold">干净空壳已就绪</div>
        <p className="text-[10.5px] leading-relaxed" style={{ color: 'var(--fg-muted)' }}>
          首次启动零冗余页面，任选一套官方整合包即可自动装配。
        </p>
      </div>

      <div className="space-y-1.5 mt-auto">
        <div className="text-[10px] font-medium px-1" style={{ color: 'var(--fg-muted)' }}>
          推荐整合包 · 点一下即刻预览
        </div>
        {[
          { id: 'hita-android-3.3.1' as const, name: 'HITA 3.3.1', meta: '全功能 + AI 确认' },
          { id: 'hita-cute-1.6.0' as const, name: 'HITA CUTE', meta: '20 套配色 + 壁纸' },
          { id: 'hita-replica-cakeni' as const, name: '晴课表', meta: 'cakeni 极简四底栏' },
        ].map((item) => (
          <button
            key={item.id}
            type="button"
            onClick={() => onSelectPreset(item.id)}
            className="w-full text-left px-3 py-2 rounded-xl border flex items-center justify-between cursor-pointer transition hover:opacity-85"
            style={{ backgroundColor: 'var(--surface)', borderColor: 'var(--border)' }}
          >
            <div>
              <div className="text-[11px] font-semibold">{item.name}</div>
              <div className="text-[9.5px]" style={{ color: 'var(--fg-muted)' }}>
                {item.meta}
              </div>
            </div>
            <span
              className="text-[9.5px] font-medium px-2 py-0.5 rounded-full"
              style={{ backgroundColor: 'var(--accent-soft)', color: 'var(--accent)' }}
            >
              切换
            </span>
          </button>
        ))}
      </div>
    </div>
  )
}

interface PresetPlaygroundSectionProps {
  pluginsData: PluginsSnapshot | null
  onGoPlugins: () => void
}

export function PresetPlaygroundSection({
  pluginsData,
  onGoPlugins,
}: PresetPlaygroundSectionProps) {
  const [selectedId, setSelectedId] = useState<PresetDemoId>('hita-android-3.3.1')

  const activeStage = useMemo(
    () => PRESET_STAGES.find((p) => p.id === selectedId) ?? PRESET_STAGES[0],
    [selectedId],
  )

  const matchedPreset = useMemo(() => {
    if (!pluginsData || selectedId === 'empty-shell') return null
    return pluginsData.presets.find((p) => p.id === selectedId) ?? null
  }, [pluginsData, selectedId])

  const totalCount = matchedPreset?.plugins.length ?? 0
  const isShellPreset = Boolean(
    matchedPreset &&
      matchedPreset.shell &&
      matchedPreset.plugins.every((p) => p.kind === 'dex'),
  )

  return (
    <section id="presets" className="py-28 sm:py-36">
      <div className="max-w-6xl mx-auto px-5 sm:px-8">
        {/* 居中极简大标题 + 1 句短副文 */}
        <Reveal className="text-center max-w-xl mx-auto space-y-3">
          <h2 className="display-title text-4xl sm:text-[46px] font-bold">
            官方整合包
          </h2>
          <p className="text-base sm:text-lg" style={{ color: 'var(--fg-muted)' }}>
            6 套官方预设与纯净空壳一键互切，不用再到处找魔改版。
          </p>
        </Reveal>

        {/* 丝滑胶囊 Tab：7 个完整入口，移动端自动折行零裁剪 */}
        <Reveal delay={0.06} className="mt-10 flex justify-center">
          <SlidingPillTabs
            layoutId="preset-playground-tabs"
            size="sm"
            wrapOnMobile
            value={selectedId}
            onChange={setSelectedId}
            options={PRESET_STAGES.map((p) => ({
              value: p.id,
              label: p.tabLabel,
            }))}
          />
        </Reveal>

        {/* 居中展示舞台：手机本体 + 左右双轻盈悬浮卫星片 */}
        <Reveal delay={0.12} className="mt-14 relative max-w-5xl mx-auto">
          <div className="relative flex flex-col lg:flex-row items-center justify-center gap-10 lg:gap-8">
            {/* 左侧悬浮视觉卡片 */}
            <div className="hidden lg:block w-56 z-10 self-center">
              <AnimatePresence mode="wait">
                <motion.div
                  key={`left-${activeStage.id}`}
                  initial={{ opacity: 0, x: -12, filter: 'blur(4px)' }}
                  animate={{ opacity: 1, x: 0, filter: 'blur(0px)' }}
                  exit={{ opacity: 0, x: 8, filter: 'blur(4px)' }}
                  transition={{ duration: 0.3, ease: [0.22, 1, 0.36, 1] }}
                  className="p-5 rounded-2xl border shadow-float backdrop-blur-xl space-y-3"
                  style={{
                    backgroundColor: 'color-mix(in srgb, var(--surface-elevated) 92%, transparent)',
                    borderColor: 'var(--border)',
                  }}
                >
                  <div className="flex items-center gap-1.5">
                    {activeStage.swatches.map((hex) => (
                      <span
                        key={hex}
                        className="w-3.5 h-3.5 rounded-full"
                        style={{ backgroundColor: hex }}
                      />
                    ))}
                  </div>
                  <div className="space-y-1">
                    <div className="text-sm font-semibold">{activeStage.leftCardTitle}</div>
                    <p className="text-xs leading-relaxed" style={{ color: 'var(--fg-muted)' }}>
                      {activeStage.leftCardMeta}
                    </p>
                  </div>
                </motion.div>
              </AnimatePresence>
            </div>

            {/* 中央主角手机壳 */}
            <div className="relative z-20">
              <PhoneFrame size="md">
                <AnimatePresence mode="wait">
                  <motion.div
                    key={activeStage.id}
                    initial={{ opacity: 0, y: 6, filter: 'blur(3px)' }}
                    animate={{ opacity: 1, y: 0, filter: 'blur(0px)' }}
                    exit={{ opacity: 0, y: -4, filter: 'blur(3px)' }}
                    transition={{ duration: 0.28, ease: [0.22, 1, 0.36, 1] }}
                    className="flex-1 flex flex-col justify-between"
                  >
                    <div className="px-4 pt-1.5 pb-2.5 flex-1 flex flex-col gap-3">
                      <div className="flex items-center justify-between gap-2">
                        <span
                          className="text-[15px] font-bold tracking-tight truncate"
                          style={{ color: activeStage.accentVar }}
                        >
                          {activeStage.headerTitle}
                        </span>
                        <span
                          className="text-[10px] font-mono px-2 py-0.5 rounded-full shrink-0"
                          style={{ backgroundColor: 'var(--surface-sub)', color: 'var(--fg-muted)' }}
                        >
                          {selectedId === 'empty-shell'
                            ? '纯净壳'
                            : isShellPreset
                              ? `${totalCount} T1 · 独立 Shell`
                              : totalCount > 0
                                ? `${totalCount} 插件`
                                : '官方预设'}
                        </span>
                      </div>

                      <PresetScreenCanvas
                        stage={activeStage}
                        onSelectPreset={setSelectedId}
                      />
                    </div>

                    {/* 底部悬浮胶囊导航预览（暗色模式高对比度自适应） */}
                    <div className="px-3 pb-1">
                      <div
                        className="px-1.5 py-1.5 rounded-full border flex items-center justify-around gap-0.5"
                        style={{
                          backgroundColor: 'var(--surface-elevated)',
                          borderColor: 'var(--border)',
                        }}
                      >
                        {activeStage.tabs.map((tab, idx) => {
                          const isActive = idx === activeStage.activeTabIndex
                          return (
                            <span
                              key={tab}
                              className="text-[9px] font-medium px-2 py-1 rounded-full whitespace-nowrap"
                              style={
                                isActive
                                  ? {
                                      backgroundColor: `color-mix(in srgb, ${activeStage.accentVar} 16%, transparent)`,
                                      color: activeStage.accentVar,
                                    }
                                  : { color: 'var(--fg-muted)' }
                              }
                            >
                              {tab}
                            </span>
                          )
                        })}
                      </div>
                    </div>
                  </motion.div>
                </AnimatePresence>
              </PhoneFrame>
            </div>

            {/* 右侧悬浮模块胶囊 */}
            <div className="hidden lg:block w-56 z-10 self-end mb-12">
              <AnimatePresence mode="wait">
                <motion.div
                  key={`right-${activeStage.id}`}
                  initial={{ opacity: 0, x: 12, filter: 'blur(4px)' }}
                  animate={{ opacity: 1, x: 0, filter: 'blur(0px)' }}
                  exit={{ opacity: 0, x: -8, filter: 'blur(4px)' }}
                  transition={{ duration: 0.3, ease: [0.22, 1, 0.36, 1] }}
                  className="p-5 rounded-2xl border shadow-float backdrop-blur-xl space-y-3"
                  style={{
                    backgroundColor: 'color-mix(in srgb, var(--surface-elevated) 92%, transparent)',
                    borderColor: 'var(--border)',
                  }}
                >
                  <div className="flex items-center justify-between text-xs">
                    <span className="font-semibold">{activeStage.rightCardTitle}</span>
                    {totalCount > 0 && (
                      <span className="font-mono" style={{ color: activeStage.accentVar }}>
                        {totalCount} 项
                      </span>
                    )}
                  </div>
                  <div className="flex flex-wrap gap-1.5">
                    {activeStage.rightCardChips.map((chip) => (
                      <span
                        key={chip}
                        className="px-2 py-0.5 rounded-md text-[10.5px] font-mono"
                        style={{
                          backgroundColor: 'var(--surface-sub)',
                          color: 'var(--fg-secondary)',
                        }}
                      >
                        {chip}
                      </span>
                    ))}
                  </div>
                </motion.div>
              </AnimatePresence>
            </div>
          </div>

          {/* 底部极简一句说明 + 跳转链接 */}
          <div className="mt-10 text-center space-y-3">
            <AnimatePresence mode="wait">
              <motion.p
                key={`sub-${activeStage.id}`}
                initial={{ opacity: 0, y: 4 }}
                animate={{ opacity: 1, y: 0 }}
                exit={{ opacity: 0, y: -4 }}
                transition={{ duration: 0.22 }}
                className="text-sm sm:text-base"
                style={{ color: 'var(--fg-muted)' }}
              >
                {activeStage.subtitle}
              </motion.p>
            </AnimatePresence>

            <button
              type="button"
              onClick={onGoPlugins}
              className="inline-flex items-center gap-1.5 text-sm font-medium cursor-pointer group"
              style={{ color: 'var(--accent)' }}
            >
              <span>浏览全部 {pluginsData?.summary.total ?? 32} 个官方插件</span>
              <ArrowRight className="w-4 h-4 transition-transform group-hover:translate-x-0.5" />
            </button>
          </div>
        </Reveal>
      </div>
    </section>
  )
}
