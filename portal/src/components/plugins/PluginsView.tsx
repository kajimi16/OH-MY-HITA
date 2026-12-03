import { useMemo, useState } from 'react'
import { ArrowRight, ExternalLink, Layers, Package, Search, X } from 'lucide-react'
import type { PluginItem, PluginsSnapshot, PresetItem } from '../../types'
import { Reveal, SlidingPillTabs } from '../MotionPrimitives'

type TierFilter = 'all' | 'T1' | 'T2'

interface PluginsViewProps {
  pluginsData: PluginsSnapshot | null
  onGoTasks: () => void
}

function formatKb(bytes: number): string {
  if (!bytes || bytes <= 0) return '—'
  if (bytes >= 1024 * 1024) return `${(bytes / (1024 * 1024)).toFixed(2)} MB`
  return `${Math.max(1, Math.round(bytes / 1024))} KB`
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

export function PluginsView({ pluginsData, onGoTasks }: PluginsViewProps) {
  const [tier, setTier] = useState<TierFilter>('all')
  const [query, setQuery] = useState('')
  const [selectedPresetId, setSelectedPresetId] = useState<string | null>(null)

  const allPlugins = useMemo(() => {
    if (!pluginsData) return []
    return [...pluginsData.t1Plugins, ...pluginsData.t2Plugins]
  }, [pluginsData])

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
      if (tier !== 'all' && p.tier !== tier) return false
      if (presetPluginIdSet && !presetPluginIdSet.has(p.id)) return false
      if (q) {
        const hay = [
          p.name,
          p.id,
          p.description,
          humanDescription(p),
          ...p.provides,
          ...p.tags,
          p.monorepoDir ?? '',
        ]
          .join(' ')
          .toLowerCase()
        if (!hay.includes(q)) return false
      }
      return true
    })
  }, [allPlugins, tier, query, presetPluginIdSet])

  if (!pluginsData) {
    return (
      <div className="max-w-6xl mx-auto px-5 sm:px-8 py-24 text-center text-sm" style={{ color: 'var(--fg-muted)' }}>
        正在加载官方插件与整合包清单...
      </div>
    )
  }

  return (
    <div className="max-w-6xl mx-auto px-5 sm:px-8 py-12 sm:py-16 space-y-14">
      {/* 顶部标题区 */}
      <Reveal className="flex flex-col lg:flex-row lg:items-end justify-between gap-6">
        <div className="space-y-3 max-w-2xl">
          <div
            className="inline-flex items-center gap-2 px-3 py-1 rounded-full border text-xs font-mono"
            style={{
              backgroundColor: 'var(--surface-sub)',
              borderColor: 'var(--border)',
              color: 'var(--fg-secondary)',
            }}
          >
            <Package className="w-3.5 h-3.5" style={{ color: 'var(--accent)' }} />
            <span>
              {pluginsData.summary.total} 个官方插件 · {pluginsData.summary.presetCount} 套整合包 · API {pluginsData.summary.hostApiVersion}
            </span>
          </div>
          <h1 className="text-3xl sm:text-4xl font-bold tracking-tight">
            官方插件生态
          </h1>
          <p className="text-base" style={{ color: 'var(--fg-muted)' }}>
            {pluginsData.summary.t1Count} 个 T1 核心（.dex）+ {pluginsData.summary.t2Count} 个 T2 界面（.apk），支持第三方独立上架。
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
            <h2 className="text-lg font-semibold">6 套官方整合包（点击筛选所含插件）</h2>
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
                onClick={() => setSelectedPresetId((prev) => (prev === preset.id ? null : preset.id))}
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
                  <div>
                    <div className="font-semibold text-sm">{preset.name}</div>
                    <div className="text-[11px] font-mono mt-0.5" style={{ color: 'var(--fg-muted)' }}>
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
      <section className="space-y-5">
        <div className="flex flex-col md:flex-row md:items-center justify-between gap-3">
          <SlidingPillTabs
            layoutId="plugins-tier-filter"
            size="sm"
            value={tier}
            onChange={setTier}
            options={[
              { value: 'all', label: '全部插件', badge: String(pluginsData.summary.total) },
              { value: 'T1', label: 'T1 无头核心 (.dex)', badge: String(pluginsData.summary.t1Count) },
              { value: 'T2', label: 'T2 Compose UI (.apk)', badge: String(pluginsData.summary.t2Count) },
            ]}
          />

          <div className="relative w-full md:w-72">
            <Search
              className="w-3.5 h-3.5 absolute left-3.5 top-1/2 -translate-y-1/2 pointer-events-none"
              style={{ color: 'var(--fg-muted)' }}
            />
            <input
              type="text"
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              placeholder="搜索插件名称、能力或 ID..."
              className="w-full pl-9 pr-3 py-2 text-xs rounded-full border outline-none"
              style={{
                backgroundColor: 'var(--surface)',
                borderColor: 'var(--border-strong)',
                color: 'var(--fg)',
              }}
            />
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
            <p className="text-xs">可以清空搜索词或取消整合包筛选查看全部 32 个官方插件。</p>
          </div>
        ) : (
          <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-4">
            {filteredPlugins.map((plugin) => {
              const isT1 = plugin.tier === 'T1'
              return (
                <article
                  key={plugin.id}
                  className="p-5 rounded-2xl border flex flex-col justify-between gap-4 transition hover:-translate-y-0.5 shadow-soft"
                  style={{
                    backgroundColor: 'var(--surface)',
                    borderColor: 'var(--border)',
                  }}
                >
                  <div className="space-y-2.5">
                    <div className="flex items-start justify-between gap-2">
                      <div>
                        <h3 className="font-semibold text-sm sm:text-base">{plugin.name}</h3>
                        <p className="text-[11px] font-mono break-all mt-0.5" style={{ color: 'var(--fg-muted)' }}>
                          {plugin.id}
                        </p>
                      </div>
                      <span
                        className="px-2 py-0.5 rounded-full text-[11px] font-mono font-semibold shrink-0"
                        style={
                          isT1
                            ? { backgroundColor: 'var(--teal-soft)', color: 'var(--teal)' }
                            : { backgroundColor: 'var(--accent-soft)', color: 'var(--accent)' }
                        }
                      >
                        {isT1 ? 'T1 · dex' : 'T2 · UI'}
                      </span>
                    </div>

                    <p className="text-xs leading-relaxed" style={{ color: 'var(--fg-secondary)' }}>
                      {humanDescription(plugin)}
                    </p>

                    {plugin.provides.length > 0 && (
                      <div className="flex flex-wrap gap-1.5 pt-0.5">
                        {plugin.provides.slice(0, 3).map((cap) => (
                          <span
                            key={cap}
                            className="px-2 py-0.5 rounded-md text-[10px] font-mono border"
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

                  <div
                    className="pt-3 border-t flex items-center justify-between text-[11px] font-mono"
                    style={{ borderColor: 'var(--border)', color: 'var(--fg-muted)' }}
                  >
                    <span>
                      v{plugin.version} · API ≥ {plugin.minHostApi} · {formatKb(plugin.size)}
                    </span>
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
