import { useMemo, useState } from 'react'
import {
  ArrowRight,
  BookOpen,
  Check,
  ChevronDown,
  Copy,
  Download,
  ExternalLink,
  Github,
  HeartHandshake,
  Layers,
  Plus,
} from 'lucide-react'
import { AnimatePresence, motion } from 'motion/react'
import { QRCodeSVG } from 'qrcode.react'
import type { CommunitySnapshot, Contributor, PluginsSnapshot } from '../../types'
import { Reveal, SlidingPillTabs } from '../MotionPrimitives'

type DownloadPlatform = 'android' | 'desktop'

type MarqueeItem =
  | { kind: 'contributor'; key: string; contributor: Contributor }
  | {
      kind: 'ecosystem'
      key: string
      label: string
      sub?: string
      icon: 'upstream' | 'hoa' | 'plugins'
      href?: string
      action?: 'plugins' | 'tasks'
    }
  | { kind: 'cta'; key: string; label: string }

interface CommunityAndDownloadSectionProps {
  community: CommunitySnapshot | null
  plugins: PluginsSnapshot | null
  onGoTasks: () => void
  onGoPlugins: () => void
  onCopyText: (text: string, msg: string) => void
}

function formatBytes(bytes?: number | null): string | null {
  if (!bytes || bytes <= 0) return null
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`
}

function formatDate(iso?: string | null): string {
  if (!iso) return '2026年11月30日'
  const d = new Date(iso)
  if (Number.isNaN(d.getTime())) return iso
  return `${d.getFullYear()}年${d.getMonth() + 1}月${d.getDate()}日`
}

export function CommunityAndDownloadSection({
  community,
  plugins,
  onGoTasks,
  onGoPlugins,
  onCopyText,
}: CommunityAndDownloadSectionProps) {
  const [platform, setPlatform] = useState<DownloadPlatform>('android')
  const [openAccordion, setOpenAccordion] = useState<'notes' | 'verify' | null>(null)
  const [copiedKey, setCopiedKey] = useState<string | null>(null)

  const release = community?.latestRelease ?? {
    version: '0.11.0',
    tag: 'v0.11.0',
    url: 'https://github.com/kajimi16/OH-MY-HITA/releases/latest',
    mirrorUrl: 'https://ani2-ext.kajimi.cc/hita/releases/oh-my-hita-latest.apk',
    publishedAt: '2026-11-30T06:02:37Z',
    packageName: 'io.github.kajimi16.ohmyhita',
  }

  const sizeLabel = formatBytes(release.apkSizeBytes)
  const packageName = release.packageName || 'io.github.kajimi16.ohmyhita'

  const availableCount = community?.metrics.available ?? 11
  const pluginTotal = plugins?.summary.total ?? 32

  // 当真实贡献者不足 6 人时，交错穿插真实开源生态徽章与招募胶囊，避免同一头像连续重复
  const marqueeGroup = useMemo<MarqueeItem[]>(() => {
    const base = community?.contributors ?? []
    if (base.length === 0) return []

    if (base.length >= 6) {
      return [
        ...base.map((c, idx) => ({
          kind: 'contributor' as const,
          key: `c-${idx}-${c.login}`,
          contributor: c,
        })),
        {
          kind: 'cta' as const,
          key: 'cta-join',
          label: `${availableCount} 项任务开放认领 · 成为下一位贡献者`,
        },
      ]
    }

    const ecoPills: MarqueeItem[] = [
      {
        kind: 'ecosystem',
        key: 'eco-upstream',
        label: 'StupidTree · 上游致敬',
        icon: 'upstream',
        href: 'https://github.com/HIT-A/HITA_Android',
      },
      {
        kind: 'ecosystem',
        key: 'eco-hoa',
        label: 'HOA 课程资料社区',
        icon: 'hoa',
        href: 'https://hoa.moe',
      },
      {
        kind: 'ecosystem',
        key: 'eco-plugins',
        label: `${pluginTotal} 个官方插件 · 6 套整合包`,
        icon: 'plugins',
        action: 'plugins',
      },
      {
        kind: 'cta',
        key: 'eco-cta',
        label: `${availableCount} 项任务开放认领 · 成为下一位贡献者`,
      },
    ]

    const interleaved: MarqueeItem[] = []
    const slots = Math.max(base.length, ecoPills.length)
    for (let i = 0; i < slots; i++) {
      if (i < base.length) {
        interleaved.push({
          kind: 'contributor',
          key: `c-${i}-${base[i].login}`,
          contributor: base[i],
        })
      }
      if (i < ecoPills.length) {
        interleaved.push(ecoPills[i])
      }
    }
    return interleaved
  }, [community?.contributors, availableCount, pluginTotal])

  const handleInlineCopy = (key: string, text: string, msg: string) => {
    onCopyText(text, msg)
    setCopiedKey(key)
    window.setTimeout(() => setCopiedKey((prev) => (prev === key ? null : prev)), 1800)
  }

  return (
    <>
      {/* 极简开源共创段：真实贡献者头像无缝滚动带 */}
      <section id="community" className="py-24 sm:py-32">
        <Reveal className="max-w-4xl mx-auto px-5 sm:px-8 text-center space-y-7">
          <div className="space-y-3">
            <h2 className="display-title text-4xl sm:text-[44px] font-bold">
              开源共创
            </h2>
            <p className="text-base sm:text-lg" style={{ color: 'var(--fg-muted)' }}>
              手写代码或 Vibe Coding 都欢迎，挑个任务就能合并进下一版。
            </p>
          </div>

          {/* 贡献者头像无缝横向滚动带（左右羽化渐隐 + 悬停暂停） */}
          {marqueeGroup.length > 0 && (
            <div className="contributor-marquee-wrap contributor-marquee-mask overflow-hidden py-2">
              <div className="contributor-marquee-track">
                {[0, 1].map((dup) => (
                  <div
                    key={dup}
                    aria-hidden={dup === 1}
                    className="flex items-center gap-3 pr-3 shrink-0"
                  >
                    {marqueeGroup.map((item) => {
                      if (item.kind === 'contributor') {
                        const c = item.contributor
                        return (
                          <a
                            key={`${dup}-${item.key}`}
                            href={c.url}
                            target="_blank"
                            rel="noreferrer"
                            tabIndex={dup === 1 ? -1 : 0}
                            className="inline-flex items-center gap-2.5 pl-1.5 pr-3.5 py-1.5 rounded-full border transition hover:opacity-85 shrink-0"
                            style={{
                              backgroundColor: 'var(--surface)',
                              borderColor: 'var(--border)',
                            }}
                          >
                            {c.avatarUrl ? (
                              <img
                                src={c.avatarUrl}
                                alt={c.login}
                                className="w-7 h-7 rounded-full object-cover shrink-0"
                              />
                            ) : (
                              <span
                                className="w-7 h-7 rounded-full flex items-center justify-center text-[10px] font-mono shrink-0"
                                style={{ backgroundColor: 'var(--surface-sub)' }}
                              >
                                {c.login.slice(0, 2).toUpperCase()}
                              </span>
                            )}
                            <span className="text-xs font-medium whitespace-nowrap">
                              @{c.login}
                            </span>
                          </a>
                        )
                      }

                      if (item.kind === 'ecosystem') {
                        const Icon =
                          item.icon === 'upstream'
                            ? HeartHandshake
                            : item.icon === 'hoa'
                              ? BookOpen
                              : Layers
                        const iconColor =
                          item.icon === 'hoa' ? 'var(--teal)' : 'var(--accent)'

                        if (item.href) {
                          return (
                            <a
                              key={`${dup}-${item.key}`}
                              href={item.href}
                              target="_blank"
                              rel="noreferrer"
                              tabIndex={dup === 1 ? -1 : 0}
                              className="inline-flex items-center gap-2 px-3.5 py-2 rounded-full border text-xs font-medium transition hover:opacity-85 shrink-0"
                              style={{
                                backgroundColor: 'var(--surface-sub)',
                                borderColor: 'var(--border)',
                                color: 'var(--fg-secondary)',
                              }}
                            >
                              <Icon className="w-3.5 h-3.5 shrink-0" style={{ color: iconColor }} />
                              <span className="whitespace-nowrap">{item.label}</span>
                            </a>
                          )
                        }

                        return (
                          <button
                            key={`${dup}-${item.key}`}
                            type="button"
                            onClick={item.action === 'plugins' ? onGoPlugins : onGoTasks}
                            tabIndex={dup === 1 ? -1 : 0}
                            className="inline-flex items-center gap-2 px-3.5 py-2 rounded-full border text-xs font-medium cursor-pointer transition hover:opacity-85 shrink-0"
                            style={{
                              backgroundColor: 'var(--surface-sub)',
                              borderColor: 'var(--border)',
                              color: 'var(--fg-secondary)',
                            }}
                          >
                            <Icon className="w-3.5 h-3.5 shrink-0" style={{ color: iconColor }} />
                            <span className="whitespace-nowrap">{item.label}</span>
                          </button>
                        )
                      }

                      return (
                        <button
                          key={`${dup}-${item.key}`}
                          type="button"
                          onClick={onGoTasks}
                          tabIndex={dup === 1 ? -1 : 0}
                          className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-full border border-dashed text-xs font-medium cursor-pointer transition hover:opacity-85 shrink-0"
                          style={{
                            borderColor: 'var(--border-strong)',
                            color: 'var(--fg-secondary)',
                          }}
                        >
                          <Plus className="w-3.5 h-3.5 shrink-0" style={{ color: 'var(--accent)' }} />
                          <span className="whitespace-nowrap">{item.label}</span>
                        </button>
                      )
                    })}
                  </div>
                ))}
              </div>
            </div>
          )}

          <div className="flex flex-wrap items-center justify-center gap-6 text-sm font-medium">
            <button
              type="button"
              onClick={onGoTasks}
              className="inline-flex items-center gap-1.5 cursor-pointer group"
              style={{ color: 'var(--accent)' }}
            >
              <span>进入社区任务大厅（{community?.metrics.available ?? 11} 项可认领）</span>
              <ArrowRight className="w-4 h-4 transition-transform group-hover:translate-x-0.5" />
            </button>
            <button
              type="button"
              onClick={onGoPlugins}
              className="inline-flex items-center gap-1.5 cursor-pointer hover:underline"
              style={{ color: 'var(--fg-muted)' }}
            >
              <span>浏览 {plugins?.summary.total ?? 32} 个官方插件</span>
            </button>
          </div>
        </Reveal>
      </section>

      {/* 下载中心：复刻 GeniusTA 开放式两栏下载布局，无笨重外框 */}
      <section id="download" className="py-24 sm:py-32">
        <div className="max-w-4xl mx-auto px-5 sm:px-8">
          <Reveal className="flex flex-col items-center text-center space-y-5 mb-14">
            <h2 className="display-title text-4xl sm:text-[44px] font-bold">
              下载客户端
            </h2>
            <SlidingPillTabs
              layoutId="download-platform-tabs"
              size="sm"
              value={platform}
              onChange={setPlatform}
              options={[
                { value: 'android', label: 'Android', badge: `v${release.version}` },
                { value: 'desktop', label: 'Compose Desktop', badge: '预览' },
              ]}
            />
          </Reveal>

          <Reveal delay={0.08}>
            <AnimatePresence mode="wait">
              {platform === 'android' ? (
                <motion.div
                  key="android-dl"
                  initial={{ opacity: 0, y: 6, filter: 'blur(3px)' }}
                  animate={{ opacity: 1, y: 0, filter: 'blur(0px)' }}
                  exit={{ opacity: 0, y: -4, filter: 'blur(3px)' }}
                  transition={{ duration: 0.25 }}
                  className="grid grid-cols-1 md:grid-cols-12 gap-12 items-start"
                >
                  {/* 左栏：版本 + 主下载按钮 + 极细折叠项 */}
                  <div className="md:col-span-7 space-y-6">
                    <div className="space-y-2">
                      <div className="flex items-center gap-2.5">
                        <h3 className="text-2xl font-bold tracking-tight">OH-MY-HITA for Android</h3>
                        <span
                          className="px-2.5 py-0.5 rounded-full text-xs font-mono font-medium"
                          style={{ backgroundColor: 'var(--teal-soft)', color: 'var(--teal)' }}
                        >
                          v{release.version}
                        </span>
                      </div>
                      <p className="text-xs sm:text-sm" style={{ color: 'var(--fg-muted)' }}>
                        发布于 {formatDate(release.publishedAt)} · 可与原版 HITA 共存安装
                      </p>
                    </div>

                    <div className="flex flex-wrap items-center gap-3">
                      <a
                        href={release.mirrorUrl}
                        target="_blank"
                        rel="noreferrer"
                        className="inline-flex items-center gap-2 px-6 py-3 rounded-full text-sm font-medium text-white transition hover:opacity-90 active:scale-[0.98]"
                        style={{ backgroundColor: 'var(--accent)' }}
                      >
                        <Download className="w-4 h-4" />
                        <span>
                          下载 Android 安装包{sizeLabel ? `（${sizeLabel}）` : ''}
                        </span>
                      </a>

                      <a
                        href={release.url}
                        target="_blank"
                        rel="noreferrer"
                        className="inline-flex items-center gap-1.5 px-5 py-3 rounded-full border text-sm font-medium transition hover:opacity-88 active:scale-[0.98]"
                        style={{
                          backgroundColor: 'var(--surface-sub)',
                          borderColor: 'var(--border)',
                          color: 'var(--fg)',
                        }}
                      >
                        <Github className="w-4 h-4" />
                        <span>GitHub Releases</span>
                      </a>
                    </div>

                    {/* 极细折叠区（显式 border-t 绑定 var(--border)，避免 Tailwind v4 divide-y currentColor 瑕疵） */}
                    <div className="border-y" style={{ borderColor: 'var(--border)' }}>
                      <div>
                        <button
                          type="button"
                          onClick={() => setOpenAccordion((prev) => (prev === 'notes' ? null : 'notes'))}
                          className="w-full py-3.5 flex items-center justify-between text-sm font-medium cursor-pointer"
                        >
                          <span>更新说明</span>
                          <ChevronDown
                            className={`w-4 h-4 transition-transform ${openAccordion === 'notes' ? 'rotate-180' : ''}`}
                            style={{ color: 'var(--fg-muted)' }}
                          />
                        </button>
                        <AnimatePresence initial={false}>
                          {openAccordion === 'notes' && (
                            <motion.div
                              initial={{ height: 0, opacity: 0 }}
                              animate={{ height: 'auto', opacity: 1 }}
                              exit={{ height: 0, opacity: 0 }}
                              transition={{ duration: 0.22 }}
                              className="overflow-hidden"
                            >
                              <div className="pb-4 text-xs sm:text-sm leading-relaxed space-y-2" style={{ color: 'var(--fg-muted)' }}>
                                {release.notes ? (
                                  <p className="whitespace-pre-line">{release.notes}</p>
                                ) : (
                                  <ul className="list-disc pl-5 space-y-1">
                                    <li>宿主落地插件清单 v2 与依赖解析器（HITA_API_VERSION = 15）。</li>
                                    <li>首次启动默认空壳，市场内 6 套官方整合包一键切换。</li>
                                    <li>可与原版 HITA 共存安装，互不覆盖数据。</li>
                                  </ul>
                                )}
                                <a
                                  href={release.url}
                                  target="_blank"
                                  rel="noreferrer"
                                  className="inline-flex items-center gap-1 text-xs font-medium hover:underline"
                                  style={{ color: 'var(--accent)' }}
                                >
                                  <span>完整 Release 日志</span>
                                  <ExternalLink className="w-3 h-3" />
                                </a>
                              </div>
                            </motion.div>
                          )}
                        </AnimatePresence>
                      </div>

                      <div className="border-t" style={{ borderColor: 'var(--border)' }}>
                        <button
                          type="button"
                          onClick={() => setOpenAccordion((prev) => (prev === 'verify' ? null : 'verify'))}
                          className="w-full py-3.5 flex items-center justify-between text-sm font-medium cursor-pointer"
                        >
                          <span>安装信息与校验</span>
                          <ChevronDown
                            className={`w-4 h-4 transition-transform ${openAccordion === 'verify' ? 'rotate-180' : ''}`}
                            style={{ color: 'var(--fg-muted)' }}
                          />
                        </button>
                        <AnimatePresence initial={false}>
                          {openAccordion === 'verify' && (
                            <motion.div
                              initial={{ height: 0, opacity: 0 }}
                              animate={{ height: 'auto', opacity: 1 }}
                              exit={{ height: 0, opacity: 0 }}
                              transition={{ duration: 0.22 }}
                              className="overflow-hidden"
                            >
                              <div className="pb-4 space-y-3 text-xs" style={{ color: 'var(--fg-muted)' }}>
                                <div className="flex flex-wrap items-center justify-between gap-2">
                                  <span>应用包名</span>
                                  <code className="font-mono" style={{ color: 'var(--fg)' }}>
                                    {packageName}
                                  </code>
                                </div>
                                {release.apkSha256 && (
                                  <div className="space-y-1.5">
                                    <div className="flex items-center justify-between">
                                      <span>SHA-256</span>
                                      <button
                                        type="button"
                                        onClick={() =>
                                          handleInlineCopy('sha', release.apkSha256!, '已复制 SHA-256 校验值')
                                        }
                                        className="inline-flex items-center gap-1 cursor-pointer hover:underline"
                                        style={{ color: 'var(--fg)' }}
                                      >
                                        {copiedKey === 'sha' ? (
                                          <>
                                            <Check className="w-3 h-3" style={{ color: 'var(--teal)' }} />
                                            <span>已复制</span>
                                          </>
                                        ) : (
                                          <>
                                            <Copy className="w-3 h-3" />
                                            <span>复制校验值</span>
                                          </>
                                        )}
                                      </button>
                                    </div>
                                    <code className="block font-mono text-[11px] break-all" style={{ color: 'var(--fg-secondary)' }}>
                                      {release.apkSha256}
                                    </code>
                                  </div>
                                )}
                                <div className="flex flex-wrap items-center justify-between gap-2">
                                  <span>国内高速镜像（每小时同步）</span>
                                  <a
                                    href="https://ani2-ext.kajimi.cc/hita/releases/index.json"
                                    target="_blank"
                                    rel="noreferrer"
                                    className="font-mono hover:underline"
                                    style={{ color: 'var(--accent)' }}
                                  >
                                    index.json
                                  </a>
                                </div>
                              </div>
                            </motion.div>
                          )}
                        </AnimatePresence>
                      </div>
                    </div>
                  </div>

                  {/* 右栏：干净无框独立二维码（复刻 GeniusTA 右侧二维码视觉） */}
                  <div className="md:col-span-5 flex flex-col items-center md:items-end justify-center pt-2">
                    <div className="text-center space-y-3">
                      <div className="bg-white p-3 rounded-2xl shadow-soft inline-flex">
                        <QRCodeSVG
                          value={release.mirrorUrl}
                          size={164}
                          level="M"
                          bgColor="#ffffff"
                          fgColor="#111113"
                        />
                      </div>
                      <div className="text-xs" style={{ color: 'var(--fg-muted)' }}>
                        手机扫码下载
                      </div>
                    </div>
                  </div>
                </motion.div>
              ) : (
                <motion.div
                  key="desktop-dl"
                  initial={{ opacity: 0, y: 6, filter: 'blur(3px)' }}
                  animate={{ opacity: 1, y: 0, filter: 'blur(0px)' }}
                  exit={{ opacity: 0, y: -4, filter: 'blur(3px)' }}
                  transition={{ duration: 0.25 }}
                  className="max-w-2xl mx-auto text-center space-y-5"
                >
                  <div className="space-y-2">
                    <h3 className="text-2xl font-bold tracking-tight">Compose Desktop（开发中预览）</h3>
                    <p className="text-sm sm:text-base" style={{ color: 'var(--fg-muted)' }}>
                      纯 JVM 桌面端（DESKTOP_API_VERSION = 1），已跑通 Ubuntu .deb / AppImage、ICS 课表导入与本地 JAR 插件。
                    </p>
                  </div>
                  <div className="flex flex-wrap items-center justify-center gap-4 pt-2">
                    <a
                      href={`${community?.repoUrl ?? 'https://github.com/kajimi16/OH-MY-HITA'}/releases`}
                      target="_blank"
                      rel="noreferrer"
                      className="inline-flex items-center gap-2 px-6 py-3 rounded-full text-sm font-medium text-white transition hover:opacity-90"
                      style={{ backgroundColor: 'var(--accent)' }}
                    >
                      <Github className="w-4 h-4" />
                      <span>查看 Releases 与构建产物</span>
                    </a>
                    <button
                      type="button"
                      onClick={onGoTasks}
                      className="inline-flex items-center gap-1.5 text-sm font-medium cursor-pointer hover:underline"
                      style={{ color: 'var(--fg-muted)' }}
                    >
                      <span>查看桌面端开发进度 →</span>
                    </button>
                  </div>
                </motion.div>
              )}
            </AnimatePresence>
          </Reveal>
        </div>
      </section>
    </>
  )
}
