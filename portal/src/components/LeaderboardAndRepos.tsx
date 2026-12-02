import { Award, ExternalLink, Layers } from 'lucide-react'
import type { CommunitySnapshot } from '../types'

interface LeaderboardAndReposProps {
  data: CommunitySnapshot
}

export function LeaderboardAndRepos({ data }: LeaderboardAndReposProps) {
  return (
    <section id="leaderboard" className="grid grid-cols-1 lg:grid-cols-2 gap-4">
      {/* 贡献者榜单 */}
      <div
        className="p-5 rounded-xl border space-y-3"
        style={{ backgroundColor: 'var(--surface)', borderColor: 'var(--border)' }}
      >
        <div className="flex items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <Award className="w-4 h-4" style={{ color: 'var(--accent)' }} />
            <h2 className="text-base font-semibold">贡献者榜</h2>
          </div>
          <a
            href={`${data.repoUrl}/graphs/contributors`}
            target="_blank"
            rel="noreferrer"
            className="text-xs inline-flex items-center gap-1 hover:underline"
            style={{ color: 'var(--fg-muted)' }}
          >
            <span>完整统计</span>
            <ExternalLink className="w-3 h-3" />
          </a>
        </div>

        <div className="space-y-2">
          {data.contributors.slice(0, 8).map((c, idx) => (
            <a
              key={c.login}
              href={c.url}
              target="_blank"
              rel="noreferrer"
              className="p-2.5 rounded-lg border flex items-center justify-between gap-3 transition hover:opacity-90"
              style={{ backgroundColor: 'var(--surface-sub)', borderColor: 'var(--border)' }}
            >
              <div className="flex items-center gap-2.5 min-w-0">
                <span className="font-mono font-bold text-xs w-6 text-center" style={{ color: 'var(--accent)' }}>
                  #{idx + 1}
                </span>
                {c.avatarUrl ? (
                  <img src={c.avatarUrl} alt={c.login} className="w-7 h-7 rounded-full border shrink-0" style={{ borderColor: 'var(--border)' }} />
                ) : (
                  <div className="w-7 h-7 rounded-full border shrink-0 flex items-center justify-center text-xs font-mono" style={{ borderColor: 'var(--border)' }}>
                    {c.login.slice(0, 2).toUpperCase()}
                  </div>
                )}
                <div className="min-w-0">
                  <div className="font-semibold text-xs sm:text-sm truncate">{c.login}</div>
                  <div className="text-xs" style={{ color: 'var(--fg-muted)' }}>
                    已合并 {c.mergedPrs} 个 PR · {c.commits} 次提交
                  </div>
                </div>
              </div>
              <span
                className="px-2 py-0.5 rounded border text-xs font-mono shrink-0"
                style={{
                  backgroundColor: 'var(--surface)',
                  borderColor: 'var(--border)',
                  color: 'var(--fg-muted)',
                }}
              >
                {c.commits} commits
              </span>
            </a>
          ))}

          <a
            href="#tasks"
            className="p-2.5 rounded-lg border border-dashed flex items-center justify-between gap-2 text-xs transition hover:opacity-85"
            style={{ borderColor: 'var(--border-strong)', color: 'var(--fg-muted)' }}
          >
            <span>✨ 虚位以待：认领首个任务并合入 PR，你的头像将自动上榜</span>
            <span className="font-semibold" style={{ color: 'var(--accent)' }}>去挑任务 ↑</span>
          </a>
        </div>
      </div>

      {/* 三仓生态与社区入口 */}
      <div
        className="p-5 rounded-xl border space-y-3"
        style={{ backgroundColor: 'var(--surface)', borderColor: 'var(--border)' }}
      >
        <div className="flex items-center gap-2">
          <Layers className="w-4 h-4" style={{ color: 'var(--teal)' }} />
          <h2 className="text-base font-semibold">三仓架构与贡献入口</h2>
        </div>

        <div className="space-y-2.5 text-xs">
          <a
            href={data.repoUrl}
            target="_blank"
            rel="noreferrer"
            className="block p-3 rounded-lg border transition hover:opacity-90"
            style={{ backgroundColor: 'var(--surface-sub)', borderColor: 'var(--border)' }}
          >
            <div className="flex items-center justify-between font-semibold text-sm">
              <span>1. kajimi16/OH-MY-HITA（宿主主仓）</span>
              <ExternalLink className="w-3.5 h-3.5" style={{ color: 'var(--fg-muted)' }} />
            </div>
            <p className="mt-1 leading-relaxed" style={{ color: 'var(--fg-muted)' }}>
              Android 微内核宿主（:api / :kernel / :app）、Compose Desktop 桌面端（:desktop-*）、任务 Issue 与自动化门禁所在地。
            </p>
          </a>

          <div
            className="p-3 rounded-lg border"
            style={{ backgroundColor: 'var(--surface-sub)', borderColor: 'var(--border)' }}
          >
            <div className="flex items-center justify-between font-semibold text-sm">
              <span>2. oh-my-hita/official-plugins（筹建中）</span>
              <span className="px-2 py-0.5 rounded text-xs font-mono" style={{ backgroundColor: 'var(--surface)', border: '1px solid var(--border)' }}>
                Monorepo
              </span>
            </div>
            <p className="mt-1 leading-relaxed" style={{ color: 'var(--fg-muted)' }}>
              收敛 20+ 官方 ui-* 与 *-core 插件，统一升级至清单 v2 + API 15，并按目录增量发版。
            </p>
          </div>

          <a
            href={data.registryUrl}
            target="_blank"
            rel="noreferrer"
            className="block p-3 rounded-lg border transition hover:opacity-90"
            style={{ backgroundColor: 'var(--surface-sub)', borderColor: 'var(--border)' }}
          >
            <div className="flex items-center justify-between font-semibold text-sm">
              <span>3. oh-my-hita/registry（市场索引 & 第三方上架）</span>
              <ExternalLink className="w-3.5 h-3.5" style={{ color: 'var(--fg-muted)' }} />
            </div>
            <p className="mt-1 leading-relaxed" style={{ color: 'var(--fg-muted)' }}>
              个人脑洞插件与哈工大本部/威海教务适配器均在独立仓库开发，测试通过后向 registry 提 PR 即可上架客户端市场。
            </p>
          </a>

          <div className="pt-1 flex flex-wrap gap-2">
            <a
              href={data.discussionsUrl}
              target="_blank"
              rel="noreferrer"
              className="px-3 py-1.5 rounded-lg border font-medium transition hover:opacity-85"
              style={{ backgroundColor: 'var(--surface)', borderColor: 'var(--border-strong)', color: 'var(--fg)' }}
            >
              💬 GitHub Discussions 讨论区
            </a>
            <a
              href={`${data.repoUrl}/releases`}
              target="_blank"
              rel="noreferrer"
              className="px-3 py-1.5 rounded-lg border font-medium transition hover:opacity-85"
              style={{ backgroundColor: 'var(--surface)', borderColor: 'var(--border-strong)', color: 'var(--fg)' }}
            >
              📦 全部 Releases 版本
            </a>
          </div>
        </div>
      </div>
    </section>
  )
}
