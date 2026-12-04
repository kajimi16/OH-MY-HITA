import { useMemo, useState } from 'react'
import {
  ArrowRight,
  BadgeCheck,
  Check,
  Copy,
  Download,
  ExternalLink,
  Layers,
  Monitor,
  Package,
  Search,
  ShieldCheck,
  Smartphone,
  Users,
  X,
} from 'lucide-react'
import type { PluginItem, PluginsSnapshot, PresetItem, TrustTier } from '../../types'
import { Reveal, SlidingPillTabs } from '../MotionPrimitives'

type TierFilter = 'all' | 'T1' | 'T2' | 'T3'
type PlatformFilter = 'all' | 'android' | 'desktop'
type TrustFilter = 'all' | TrustTier

const pluginPlatform = (p: PluginItem): 'android' | 'desktop' =>
  p.platform ?? (p.type === 'jar' ? 'desktop' : 'android')

const OFFICIAL_REPO_HOSTS = [
  'https://github.com/oh-my-hita/',
  'https://github.com/kajimi16/oh-my-hita',
]

function resolvePluginTrustTier(p: PluginItem): TrustTier {
  if (p.trustTier === 'official' || p.trustTier === 'verified' || p.trustTier === 'community') {
    return p.trustTier
  }
  if (p.source === 'sample') return 'official'
  const repoLower = (p.repo || '').trim().toLowerCase().replace(/\/+$/, '')
  if (
    repoLower &&
    OFFICIAL_REPO_HOSTS.some((prefix) => {
      const normalized = prefix.replace(/\/+$/, '')
      return repoLower === normalized || repoLower.startsWith(`${normalized}/`)
    })
  ) {
    return 'official'
  }
  return 'community'
}

const typeLabels: Record<PluginItem['type'], string> = {
  dex: 'T1 · DEX',
  ui: 'T2 · UI',
  apk: 'T3 · APK',
  jar: 'Desktop · JAR',
}

interface TrustBadgeStyle {
  label: string
  english: string
  tooltip: string
  summaryHint: string
  bg: string
  fg: string
  border: string
}

const TRUST_TIER_META: Record<TrustTier, TrustBadgeStyle> = {
  official: {
    label: '官方',
    english: 'Official',
    tooltip: 'Official · 官方仓库构建与发布，受完整 Registry 信任策略保护',
    summaryHint: '官方仓库构建与签名发布',
    bg: 'var(--good-bg)',
    fg: 'var(--good-fg)',
    border: 'var(--good-border)',
  },
  verified: {
    label: '认证社区',
    english: 'Verified',
    tooltip: 'Verified · 列入 Registry 认证白名单的社区核心提供者，受能力白名单约束',
    summaryHint: '白名单认证的社区核心提供者',
    bg: 'var(--accent-soft)',
    fg: 'var(--accent)',
    border: 'var(--accent-soft-border)',
  },
  community: {
    label: '社区',
    english: 'Community',
    tooltip: 'Community · 社区开源扩展插件，禁止声明 hita.* 宿主保留能力，建议核对源码与 SHA-256',
    summaryHint: '第三方开源扩展，建议核对源码与校验值',
    bg: 'var(--warn-bg)',
    fg: 'var(--warn-fg)',
    border: 'var(--warn-border)',
  },
}

interface PluginsViewProps {
  pluginsData: PluginsSnapshot | null
  onGoTasks: () => void
  onCopyText?: (text: string, msg: string) => void
}

function formatKb(bytes: number): string {
  if (!bytes || bytes <= 0) return '—'
  if (bytes >= 1024 * 1024) return `${(bytes / (1024 * 1024)).toFixed(2)} MB`
  return `${Math.max(1, Math.round(bytes / 1024))} KB`
}

function shortHash(hash: string): string {
  if (hash.length <= 16) return hash
  return `${hash.slice(0, 10)}…${hash.slice(-6)}`
}

function humanDescription(p: PluginItem): string {
  const generic = p.description === 'OH-MY-HITA 官方界面插件' || !p.description.trim()
  if (!generic) return p.description
  const reasons = p.dependencies
    .map((d) => d.reason)
    .filter((r): r is string => Boolean(r && r.trim()))
  if (reasons.length > 0) {
    return `官方 Compose 界面插件：${reasons.join('、')}。`
  }
  if (p.mainTabs && p.mainTabs.length > 0) {
    return `官方 Compose 界面插件，提供「${p.mainTabs.map((t) => t.title).join(' / ')}」主导航入口。`
  }
  return 'OH-MY-HITA 官方热插拔 Compose 界面插件，可在市场随时按需启用或停用。'
}

function TrustIcon({ tier, className = 'w-3 h-3' }: { tier: TrustTier; className?: string }) {
  if (tier === 'official') return <ShieldCheck className={className} />
  if (tier === 'verified') return <BadgeCheck className={className} />
  return <Users className={className} />
}

export function PluginsView({ pluginsData, onGoTasks, onCopyText }: PluginsViewProps) {
  const [tier, setTier] = useState<TierFilter>('all')
  const [platform, setPlatform] = useState<PlatformFilter>('all')
  const [trustFilter, setTrustFilter] = useState<TrustFilter>('all')
  const [query, setQuery] = useState('')
  const [selectedPresetId, setSelectedPresetId] = useState<string | null>(null)
  const [copiedId, setCopiedId] = useState<string | null>(null)

  const allPlugins = useMemo(() => {
    if (!pluginsData) return []
    const combined = [
      ...pluginsData.t1Plugins,
      ...pluginsData.t2Plugins,
      ...(pluginsData.extraPlugins ?? []),
      ...(pluginsData.desktopPlugins ?? []),
    ]
    const seen = new Set<string>()
    return combined.filter((p) => {
      const uid = `${pluginPlatform(p)}:${p.id}`
      if (seen.has(uid)) return false
      seen.add(uid)
      return true
    })
  }, [pluginsData])

  const counts = useMemo(() => {
    let android = 0
    let desktop = 0
    let desktopRegistry = 0
    let t1 = 0
    let t2 = 0
    let t3 = 0
    const trust: Record<TrustTier, number> = { official: 0, verified: 0, community: 0 }

    for (const p of allPlugins) {
      const plat = pluginPlatform(p)
      if (plat === 'desktop') {
        desktop += 1
        if (p.source !== 'sample') desktopRegistry += 1
      } else {
        android += 1
      }
      if (p.tier === 'T1') t1 += 1
      else if (p.tier === 'T2') t2 += 1
      else if (p.tier === 'T3') t3 += 1
      trust[resolvePluginTrustTier(p)] += 1
    }

    return {
      total: allPlugins.length,
      android,
      desktop,
      desktopRegistry,
      t1,
      t2,
      t3,
      trust,
    }
  }, [allPlugins])

  const selectedPreset: PresetItem | null = useMemo(() => {
    if (!pluginsData || !selectedPresetId) return null
    return pluginsData.presets.find((p) => p.id === selectedPresetId) ?? null
  }, [pluginsData, selectedPresetId])

  const presetPluginIdSet = useMemo(() => {
    if (!selectedPreset) return null
    return new Set(selectedPreset.plugins.map((p) => p.id))
  }, [selectedPreset])

  const filteredPlugins = useMemo(() => {
    const q = query.trim().toLowerCase()
    return allPlugins.filter((p) => {
      const plat = pluginPlatform(p)
      const trustTier = resolvePluginTrustTier(p)
      if (platform !== 'all' && plat !== platform) return false
      if (tier !== 'all' && p.tier !== tier) return false
      if (trustFilter !== 'all' && trustTier !== trustFilter) return false
      if (presetPluginIdSet && !presetPluginIdSet.has(p.id)) return false
      if (q) {
        const trustMeta = TRUST_TIER_META[trustTier]
        const hay = [
          p.name,
          p.id,
          p.description,
          humanDescription(p),
          p.version,
          p.author,
          plat,
          plat === 'desktop' ? '桌面 桌面端 jar' : 'android 安卓',
          trustTier,
          trustMeta.label,
          trustMeta.english,
          p.sha256 ?? '',
          ...p.provides,
          ...(p.capabilities ?? []),
          ...p.dependencies.flatMap((dep) => [dep.capability, dep.id, dep.reason]),
          ...p.tags,
          p.monorepoDir ?? '',
        ]
          .join(' ')
          .toLowerCase()
        if (!hay.includes(q)) return false
      }
      return true
    })
  }, [allPlugins, platform, tier, trustFilter, query, presetPluginIdSet])

  const hasActiveFilters =
    platform !== 'all' || tier !== 'all' || trustFilter !== 'all' || Boolean(query.trim()) || Boolean(selectedPresetId)

  const resetAllFilters = () => {
    setQuery('')
    setPlatform('all')
    setTier('all')
    setTrustFilter('all')
    setSelectedPresetId(null)
  }

  const handleCopySha256 = (plugin: PluginItem) => {
    if (!plugin.sha256) return
    const msg = `已复制「${plugin.name}」的 SHA-256 校验值`
    if (onCopyText) {
      onCopyText(plugin.sha256, msg)
    } else if (navigator.clipboard?.writeText) {
      navigator.clipboard.writeText(plugin.sha256).catch(() => {})
    }
    const uid = `${pluginPlatform(plugin)}:${plugin.id}`
    setCopiedId(uid)
    window.setTimeout(() => {
      setCopiedId((prev) => (prev === uid ? null : prev))
    }, 1800)
  }

  if (!pluginsData) {
    return (
      <div className="max-w-6xl mx-auto px-5 sm:px-8 py-24 text-center text-sm" style={{ color: 'var(--fg-muted)' }}>
        正在加载官方插件与整合包清单...
      </div>
    )
  }

  const desktopApiVersion = pluginsData.summary.desktopApiVersion ?? 2
  const hostApiVersion = pluginsData.summary.hostApiVersion ?? 15

  return (
    <div className="max-w-6xl mx-auto px-5 sm:px-8 py-12 sm:py-16 space-y-14">
      {/* 顶部标题区 */}
      <Reveal className="flex flex-col lg:flex-row lg:items-end justify-between gap-6">
        <div className="space-y-3 max-w-2xl">
          <div
            className="inline-flex flex-wrap items-center gap-2 px-3 py-1 rounded-full border text-xs font-mono"
            style={{
              backgroundColor: 'var(--surface-sub)',
              borderColor: 'var(--border)',
              color: 'var(--fg-secondary)',
            }}
          >
            <Package className="w-3.5 h-3.5 shrink-0" style={{ color: 'var(--accent)' }} />
            <span>
              {counts.total} 个插件条目 · {counts.desktop} 个桌面端 · {pluginsData.presets.length} 套整合包 · Android API{' '}
              {hostApiVersion} · Desktop API {desktopApiVersion}
            </span>
          </div>
          <h1 className="text-3xl sm:text-4xl font-bold tracking-tight">
            插件生态与信任目录
          </h1>
          <p className="text-base leading-relaxed" style={{ color: 'var(--fg-muted)' }}>
            统一浏览 Android（T1 核心 / T2 界面）与 Compose Desktop（.jar）插件及整合包，标注 Registry 三级信任等级，展开详情可查看能力、依赖与 SHA-256 校验值。
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2.5 text-xs shrink-0">
          <a
            href="https://github.com/oh-my-hita/official-plugins"
            target="_blank"
            rel="noreferrer"
            className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-full border font-medium transition hover:opacity-85"
            style={{
              backgroundColor: 'var(--surface)',
              borderColor: 'var(--border-strong)',
              color: 'var(--fg)',
            }}
          >
            <span>official-plugins Monorepo</span>
            <ExternalLink className="w-3.5 h-3.5" />
          </a>
          <a
            href="https://github.com/oh-my-hita/registry"
            target="_blank"
            rel="noreferrer"
            className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-full border font-medium transition hover:opacity-85"
            style={{
              backgroundColor: 'var(--surface-sub)',
              borderColor: 'var(--border)',
              color: 'var(--fg)',
            }}
          >
            <span>第三方上架 Registry</span>
            <ExternalLink className="w-3.5 h-3.5" />
          </a>
        </div>
      </Reveal>

      {/* 官方整合包速览（点击可筛选对应包含的插件） */}
      <section className="space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <Layers className="w-4 h-4" style={{ color: 'var(--accent)' }} />
            <h2 className="text-lg font-semibold">
              {pluginsData.presets.length} 套官方整合包（点击筛选所含插件）
            </h2>
          </div>
          {selectedPreset && (
            <button
              type="button"
              onClick={() => setSelectedPresetId(null)}
              className="inline-flex items-center gap-1 px-2.5 py-1 rounded-full border text-xs cursor-pointer"
              style={{
                backgroundColor: 'var(--accent-soft)',
                borderColor: 'var(--accent-soft-border)',
                color: 'var(--accent)',
              }}
            >
              <span>正在筛选：{selectedPreset.name}</span>
              <X className="w-3.5 h-3.5" />
            </button>
          )}
        </div>

        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-3.5">
          {pluginsData.presets.map((preset) => {
            const active = selectedPresetId === preset.id
            const dexCount = preset.plugins.filter((p) => p.kind === 'dex').length
            const uiCount = preset.plugins.filter((p) => p.kind === 'ui').length
            return (
              <button
                key={preset.id}
                type="button"
                aria-pressed={active}
                onClick={() => {
                  setSelectedPresetId(active ? null : preset.id)
                  if (!active) {
                    setPlatform('all')
                    setTier('all')
                    setTrustFilter('all')
                  }
                }}
                className="text-left p-4 rounded-2xl border cursor-pointer transition-all hover:-translate-y-0.5 space-y-2.5"
                style={
                  active
                    ? {
                        backgroundColor: 'var(--accent-soft)',
                        borderColor: 'var(--accent)',
                      }
                    : {
                        backgroundColor: 'var(--surface)',
                        borderColor: 'var(--border)',
                      }
                }
              >
                <div className="flex items-start justify-between gap-2">
                  <div className="min-w-0">
                    <div className="font-semibold text-sm">{preset.name}</div>
                    <div className="text-[11px] font-mono mt-0.5 truncate" style={{ color: 'var(--fg-muted)' }}>
                      {preset.id}
                    </div>
                  </div>
                  <span
                    className="text-[11px] font-mono px-2 py-0.5 rounded-full shrink-0"
                    style={{
                      backgroundColor: 'var(--surface-sub)',
                      color: active ? 'var(--accent)' : 'var(--fg-secondary)',
                    }}
                  >
                    {uiCount === 0 && preset.shell
                      ? `${dexCount} T1 · 独立 Shell`
                      : `${dexCount} T1 · ${uiCount} T2`}
                  </span>
                </div>
                <p className="text-xs leading-relaxed line-clamp-2" style={{ color: 'var(--fg-muted)' }}>
                  {preset.description}
                </p>
              </button>
            )
          })}
        </div>
      </section>

      {/* 插件目录筛选与网格 */}
      <section className="space-y-5" aria-labelledby="plugin-catalog-heading">
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-2">
          <h2 id="plugin-catalog-heading" className="text-xl font-semibold">
            插件目录
          </h2>
          {/* 三级信任图例 */}
          <div className="flex flex-wrap items-center gap-2 text-[11px]" style={{ color: 'var(--fg-muted)' }}>
            <span>三级信任：</span>
            {(['official', 'verified', 'community'] as const).map((level) => {
              const meta = TRUST_TIER_META[level]
              return (
                <span
                  key={level}
                  title={meta.tooltip}
                  className="inline-flex items-center gap-1 px-2 py-0.5 rounded-full border font-medium"
                  style={{
                    backgroundColor: meta.bg,
                    color: meta.fg,
                    borderColor: meta.border,
                  }}
                >
                  <TrustIcon tier={level} className="w-3 h-3" />
                  <span>{meta.label}</span>
                </span>
              )
            })}
          </div>
        </div>

        {/* 筛选控件区 */}
        <div className="space-y-3">
          {/* 第一行：平台筛选胶囊 + 搜索框 */}
          <div className="flex flex-col md:flex-row md:items-center justify-between gap-3">
            <div className="flex flex-wrap items-center gap-2.5">
              <SlidingPillTabs<PlatformFilter>
                layoutId="plugins-platform-filter"
                size="sm"
                value={platform}
                onChange={(next) => {
                  setPlatform(next)
                  if (next === 'desktop') {
                    setTier('all')
                    setSelectedPresetId(null)
                  }
                }}
                options={[
                  { value: 'all', label: '全部', badge: String(counts.total) },
                  { value: 'android', label: 'Android', badge: String(counts.android) },
                  { value: 'desktop', label: '桌面端', badge: String(counts.desktop) },
                ]}
              />

              <SlidingPillTabs<TrustFilter>
                layoutId="plugins-trust-filter"
                size="sm"
                value={trustFilter}
                onChange={setTrustFilter}
                options={[
                  { value: 'all', label: '全部信任' },
                  { value: 'official', label: '官方', badge: String(counts.trust.official) },
                  { value: 'verified', label: '认证社区', badge: String(counts.trust.verified) },
                  { value: 'community', label: '社区', badge: String(counts.trust.community) },
                ]}
              />
            </div>

            <div className="relative w-full md:w-72 shrink-0">
              <Search
                className="w-3.5 h-3.5 absolute left-3.5 top-1/2 -translate-y-1/2 pointer-events-none"
                style={{ color: 'var(--fg-muted)' }}
              />
              <input
                type="search"
                aria-label="搜索插件"
                value={query}
                onChange={(e) => setQuery(e.target.value)}
                placeholder="搜索名称、ID、能力或信任等级..."
                className="w-full pl-9 pr-3 py-2 text-xs rounded-full border outline-none"
                style={{
                  backgroundColor: 'var(--surface)',
                  borderColor: 'var(--border-strong)',
                  color: 'var(--fg)',
                }}
              />
            </div>
          </div>

          {/* 第二行：Android 形态筛选 / 桌面端契约说明 */}
          <div className="flex flex-wrap items-center justify-between gap-3">
            {platform !== 'desktop' ? (
              <SlidingPillTabs<TierFilter>
                layoutId="plugins-tier-filter"
                size="sm"
                value={tier}
                onChange={setTier}
                options={[
                  { value: 'all', label: '全部形态', badge: String(platform === 'android' ? counts.android : counts.total) },
                  { value: 'T1', label: 'T1 无头核心 (.dex)', badge: String(counts.t1) },
                  { value: 'T2', label: 'T2 界面', badge: String(counts.t2) },
                  ...(counts.t3 > 0 ? [{ value: 'T3' as const, label: 'T3 独立 APK', badge: String(counts.t3) }] : []),
                ]}
              />
            ) : (
              <div
                className="inline-flex flex-wrap items-center gap-2 px-3.5 py-2 rounded-2xl border text-xs"
                style={{
                  backgroundColor: 'var(--teal-soft)',
                  borderColor: 'var(--teal-soft-border)',
                  color: 'var(--teal)',
                }}
              >
                <Monitor className="w-3.5 h-3.5 shrink-0" />
                <span>
                  Compose Desktop 插件契约 <strong>API v{desktopApiVersion}</strong> ·{' '}
                  {counts.desktopRegistry} 个正式上架 .jar 插件可在桌面端「插件市场」在线一键安装
                </span>
              </div>
            )}

            <div className="flex items-center gap-2.5 text-xs" aria-live="polite" style={{ color: 'var(--fg-muted)' }}>
              <span>
                显示 {filteredPlugins.length} / {allPlugins.length} 个条目
              </span>
              {hasActiveFilters && (
                <button
                  type="button"
                  onClick={resetAllFilters}
                  className="underline cursor-pointer hover:opacity-80"
                  style={{ color: 'var(--accent)' }}
                >
                  重置筛选
                </button>
              )}
            </div>
          </div>
        </div>

        {filteredPlugins.length === 0 ? (
          <div
            className="p-10 rounded-2xl border text-center text-sm space-y-2"
            style={{ backgroundColor: 'var(--surface)', borderColor: 'var(--border)', color: 'var(--fg-muted)' }}
          >
            <p className="font-medium" style={{ color: 'var(--fg)' }}>
              当前条件下没有匹配的插件
            </p>
            <button type="button" className="underline cursor-pointer" onClick={resetAllFilters}>
              重置全部筛选
            </button>
          </div>
        ) : (
          <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-4">
            {filteredPlugins.map((plugin) => {
              const plat = pluginPlatform(plugin)
              const isDesktop = plat === 'desktop'
              const isSample = plugin.source === 'sample'
              const isT1 = plugin.tier === 'T1'
              const trustTier = resolvePluginTrustTier(plugin)
              const trustMeta = TRUST_TIER_META[trustTier]
              const uid = `${plat}:${plugin.id}`
              const apiBadgeNumber = isDesktop
                ? (plugin.requiresApi ?? plugin.minHostApi ?? desktopApiVersion)
                : (plugin.minHostApi ?? plugin.requiresApi)

              return (
                <article
                  key={uid}
                  className="p-5 rounded-2xl border flex flex-col justify-between gap-4 transition hover:-translate-y-0.5 shadow-soft min-w-0"
                  style={{
                    backgroundColor: 'var(--surface)',
                    borderColor: isDesktop && !isSample ? 'var(--teal-soft-border)' : 'var(--border)',
                  }}
                >
                  <div className="space-y-3 min-w-0">
                    {/* 标题 + 类型与信任徽章 */}
                    <div className="flex items-start justify-between gap-2">
                      <div className="min-w-0">
                        <h3 className="font-semibold text-sm sm:text-base leading-snug break-words">
                          {plugin.name}
                        </h3>
                        <p className="text-[11px] font-mono break-all mt-0.5" style={{ color: 'var(--fg-muted)' }}>
                          {plugin.id}
                        </p>
                      </div>
                      <span
                        className="px-2 py-0.5 rounded-full text-[11px] font-mono font-semibold shrink-0"
                        style={
                          isT1 || isDesktop
                            ? { backgroundColor: 'var(--teal-soft)', color: 'var(--teal)' }
                            : { backgroundColor: 'var(--accent-soft)', color: 'var(--accent)' }
                        }
                      >
                        {typeLabels[plugin.type]}
                      </span>
                    </div>

                    {/* 三级信任徽章 + 平台/来源标签行 */}
                    <div className="flex flex-wrap items-center gap-1.5">
                      <span
                        title={trustMeta.tooltip}
                        className="inline-flex items-center gap-1 px-2 py-0.5 rounded-full border text-[11px] font-medium"
                        style={{
                          backgroundColor: trustMeta.bg,
                          color: trustMeta.fg,
                          borderColor: trustMeta.border,
                        }}
                      >
                        <TrustIcon tier={trustTier} className="w-3 h-3 shrink-0" />
                        <span>{trustMeta.label}</span>
                      </span>

                      <span
                        className="inline-flex items-center gap-1 px-2 py-0.5 rounded-full border text-[11px]"
                        style={{
                          backgroundColor: 'var(--surface-sub)',
                          borderColor: 'var(--border)',
                          color: 'var(--fg-secondary)',
                        }}
                      >
                        {isDesktop ? (
                          <Monitor className="w-3 h-3 shrink-0" />
                        ) : (
                          <Smartphone className="w-3 h-3 shrink-0" />
                        )}
                        <span>{isDesktop ? '桌面端' : 'Android'}</span>
                      </span>

                      {isDesktop && (
                        <span
                          className="inline-flex items-center px-2 py-0.5 rounded-full text-[11px] font-mono border"
                          style={
                            isSample
                              ? {
                                  backgroundColor: 'var(--surface-sub)',
                                  borderColor: 'var(--border)',
                                  color: 'var(--fg-muted)',
                                }
                              : {
                                  backgroundColor: 'var(--teal-soft)',
                                  borderColor: 'var(--teal-soft-border)',
                                  color: 'var(--teal)',
                                }
                          }
                        >
                          {isSample ? '本地模板 · 需自行打包' : `Desktop API v${apiBadgeNumber}`}
                        </span>
                      )}
                    </div>

                    <p className="text-xs leading-relaxed break-words" style={{ color: 'var(--fg-secondary)' }}>
                      {humanDescription(plugin)}
                    </p>

                    {/* 桌面端安装提示条 */}
                    {isDesktop && (
                      <div
                        className="px-3 py-2 rounded-xl border text-[11px] leading-relaxed"
                        style={{
                          backgroundColor: 'var(--surface-sub)',
                          borderColor: 'var(--border)',
                          color: 'var(--fg-muted)',
                        }}
                      >
                        {isSample
                          ? '仓内纯 JVM 开发示例（sample-desktop-plugin），用于本地调试与二次开发，非在线安装产物。'
                          : '支持在 OH-MY-HITA 桌面端「插件市场」在线一键安装，也可直接下载 .jar 并核对 SHA-256。'}
                      </div>
                    )}

                    {plugin.provides.length > 0 && (
                      <div className="flex flex-wrap gap-1.5 pt-0.5">
                        {plugin.provides.slice(0, 3).map((cap) => (
                          <span
                            key={cap}
                            className="px-2 py-0.5 rounded-md text-[10px] font-mono border break-all"
                            style={{
                              backgroundColor: 'var(--surface-sub)',
                              borderColor: 'var(--border)',
                              color: 'var(--fg-muted)',
                            }}
                          >
                            {cap}
                          </span>
                        ))}
                      </div>
                    )}
                  </div>

                  <div className="space-y-3">
                    <details
                      className="text-xs border rounded-xl p-3"
                      style={{ borderColor: 'var(--border)', color: 'var(--fg-secondary)' }}
                    >
                      <summary className="cursor-pointer font-medium" style={{ color: 'var(--accent)' }}>
                        查看插件详情<span className="sr-only">：{plugin.name}</span>
                      </summary>
                      <dl className="mt-3 space-y-2 break-words">
                        <div>
                          <dt className="font-semibold">版本与作者</dt>
                          <dd>
                            {plugin.version ? `v${plugin.version}` : '未标注'} · {plugin.author || 'OH-MY-HITA'}
                          </dd>
                        </div>
                        <div>
                          <dt className="font-semibold">信任等级</dt>
                          <dd>
                            {trustMeta.label}（{trustMeta.english}）— {trustMeta.summaryHint}
                          </dd>
                        </div>
                        <div>
                          <dt className="font-semibold">运行环境</dt>
                          <dd>
                            {isDesktop
                              ? `Compose Desktop (${typeLabels[plugin.type]}) · Desktop API v${apiBadgeNumber}${
                                  plugin.minHostVersion ? ` · 宿主 ≥ ${plugin.minHostVersion}` : ''
                                }`
                              : `Android (${typeLabels[plugin.type]})${
                                  apiBadgeNumber != null ? ` · Host API ≥ ${apiBadgeNumber}` : ''
                                }${plugin.composeVersion ? ` · Compose ${plugin.composeVersion}` : ''}`}
                          </dd>
                        </div>
                        {plugin.sha256 && (
                          <div>
                            <dt className="font-semibold">SHA-256</dt>
                            <dd className="flex items-center justify-between gap-2 mt-0.5">
                              <code
                                className="font-mono text-[11px] break-all"
                                title={plugin.sha256}
                                style={{ color: 'var(--fg-muted)' }}
                              >
                                {shortHash(plugin.sha256)}
                              </code>
                              <button
                                type="button"
                                onClick={() => handleCopySha256(plugin)}
                                className="inline-flex items-center gap-1 px-2 py-0.5 rounded-md border text-[11px] shrink-0 cursor-pointer transition hover:opacity-85"
                                style={{
                                  backgroundColor: 'var(--surface-sub)',
                                  borderColor: 'var(--border-strong)',
                                  color: 'var(--fg)',
                                }}
                              >
                                {copiedId === uid ? (
                                  <>
                                    <Check className="w-3 h-3" style={{ color: 'var(--good-fg)' }} />
                                    <span>已复制</span>
                                  </>
                                ) : (
                                  <>
                                    <Copy className="w-3 h-3" />
                                    <span>复制</span>
                                  </>
                                )}
                              </button>
                            </dd>
                          </div>
                        )}
                        <div>
                          <dt className="font-semibold">提供能力</dt>
                          <dd>{plugin.provides.join('、') || '清单未声明'}</dd>
                        </div>
                        <div>
                          <dt className="font-semibold">安装依赖</dt>
                          <dd>
                            {plugin.dependencies.length === 0 ? (
                              '清单未声明'
                            ) : (
                              <ul className="list-disc pl-4 space-y-1">
                                {plugin.dependencies.map((dep, index) => (
                                  <li key={index}>
                                    {dep.capability || dep.id || '未命名依赖'}
                                    {dep.version && ` · ${dep.version}`}
                                    {dep.optional === true || dep.required === false ? ' · 可选' : ' · 必需'}
                                    {dep.reason && `：${dep.reason}`}
                                  </li>
                                ))}
                              </ul>
                            )}
                          </dd>
                        </div>
                      </dl>
                    </details>

                    <div
                      className="pt-3 border-t flex flex-wrap items-center justify-between gap-2 text-[11px] font-mono"
                      style={{ borderColor: 'var(--border)', color: 'var(--fg-muted)' }}
                    >
                      <span>
                        {plugin.version ? `v${plugin.version}` : '版本未标注'}
                        {apiBadgeNumber != null &&
                          (isDesktop ? ` · API v${apiBadgeNumber}` : ` · API ≥ ${apiBadgeNumber}`)}{' '}
                        · {formatKb(plugin.size)}
                      </span>
                      <div className="inline-flex items-center gap-2.5 shrink-0">
                        {isDesktop && plugin.sha256 && (
                          <button
                            type="button"
                            onClick={() => handleCopySha256(plugin)}
                            title={`复制 SHA-256：${plugin.sha256}`}
                            className="inline-flex items-center gap-1 hover:underline cursor-pointer"
                            style={{ color: 'var(--fg-secondary)' }}
                          >
                            {copiedId === uid ? (
                              <>
                                <Check className="w-3 h-3" style={{ color: 'var(--good-fg)' }} />
                                <span>已复制</span>
                              </>
                            ) : (
                              <>
                                <Copy className="w-3 h-3" />
                                <span>SHA-256</span>
                              </>
                            )}
                          </button>
                        )}
                        {isDesktop && !isSample && plugin.downloadUrl && (
                          <a
                            href={plugin.downloadUrl}
                            target="_blank"
                            rel="noreferrer"
                            className="inline-flex items-center gap-1 hover:underline"
                            style={{ color: 'var(--teal)' }}
                          >
                            <Download className="w-3 h-3" />
                            <span>.jar</span>
                          </a>
                        )}
                        {plugin.repo && (
                          <a
                            href={plugin.repo}
                            target="_blank"
                            rel="noreferrer"
                            className="inline-flex items-center gap-1 hover:underline"
                            style={{ color: 'var(--accent)' }}
                          >
                            <span>源码</span>
                            <ExternalLink className="w-3 h-3" />
                          </a>
                        )}
                      </div>
                    </div>
                  </div>
                </article>
              )
            })}
          </div>
        )}
      </section>

      {/* 底部共建条 */}
      <div
        className="p-6 sm:p-8 rounded-3xl border flex flex-col sm:flex-row sm:items-center justify-between gap-4"
        style={{ backgroundColor: 'var(--bg-subtle)', borderColor: 'var(--border)' }}
      >
        <div className="space-y-1">
          <h3 className="text-base sm:text-lg font-semibold">想给自己加个小功能，或者给本部/威海写教务适配？</h3>
          <p className="text-xs sm:text-sm" style={{ color: 'var(--fg-muted)' }}>
            宿主里已经备好 <code className="font-mono">sample-plugin</code>、<code className="font-mono">plugin-ui-sample</code> 和 <code className="font-mono">sample-desktop-plugin</code> 模板，直接去任务大厅挑个方向开工。
          </p>
        </div>
        <button
          type="button"
          onClick={onGoTasks}
          className="inline-flex items-center justify-center gap-1.5 px-5 py-2.5 rounded-full text-sm font-medium text-white shrink-0 cursor-pointer transition hover:opacity-92"
          style={{ backgroundColor: 'var(--accent)' }}
        >
          <span>去社区任务大厅</span>
          <ArrowRight className="w-4 h-4" />
        </button>
      </div>
    </div>
  )
}
