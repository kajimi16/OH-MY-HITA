import { MonitorDown } from 'lucide-react'
import type { CommunitySnapshot, DesktopDownloads } from '../types'

const PLATFORMS = [
  { key: 'linux', name: 'Linux', formats: '.deb / AppImage' },
  { key: 'windows', name: 'Windows', formats: '.msi / .zip' },
  { key: 'macos', name: 'macOS', formats: '.dmg' },
] as const

export function DesktopDownloadCard({ data }: { data: CommunitySnapshot | null }) {
  const downloads = data?.desktopDownloads
  const workflowUrl = downloads?.workflowUrl
    ?? `${data?.repoUrl ?? 'https://github.com/kajimi16/OH-MY-HITA'}/actions/workflows/desktop-build.yml`
  const assets: DesktopDownloads['assets'] = downloads?.assets ?? []

  return (
    <div className="min-w-0 rounded-2xl border p-4 space-y-2 text-left" style={{ background: 'var(--surface)', borderColor: 'var(--border)' }}>
      <h2 className="flex items-center gap-2 text-sm font-semibold">
        <MonitorDown size={16} style={{ color: 'var(--accent)' }} /> 桌面端下载
      </h2>
      <ul className="space-y-1.5 text-xs" style={{ color: 'var(--fg-muted)' }}>
        {PLATFORMS.map((platform) => {
          const available = assets.filter((asset) => asset.platform === platform.key)
          return (
            <li key={platform.key} className="flex flex-wrap items-baseline gap-x-2 gap-y-1">
              <span className="font-medium" style={{ color: 'var(--fg)' }}>{platform.name}</span>
              {available.length > 0 ? available.map((asset) => (
                <a key={asset.url} href={asset.url} target="_blank" rel="noreferrer" className="hover:underline" style={{ color: 'var(--accent)' }}>
                  {asset.label} {asset.source === 'ci' ? '（预览）' : '（正式）'}
                </a>
              )) : <span>{platform.formats} · 暂无已验证下载</span>}
            </li>
          )
        })}
      </ul>
      <a href={workflowUrl} target="_blank" rel="noreferrer" className="inline-block text-xs hover:underline" style={{ color: 'var(--accent)' }}>
        查看 GitHub 构建 ↗
      </a>
      {assets.some((asset) => asset.source === 'ci') && (
        <p className="text-xs" style={{ color: 'var(--fg-muted)' }}>预览产物需登录 GitHub，且会过期。</p>
      )}
    </div>
  )
}
