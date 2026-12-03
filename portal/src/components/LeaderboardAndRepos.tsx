import { Award, ExternalLink, Layers, Users } from 'lucide-react'
import type { CommunitySnapshot, Contributor, ContributorBadge } from '../types'
import { Reveal } from './MotionPrimitives'

const badgeNames: Record<ContributorBadge, [string, string]> = {
  'first-merge': ['破冰首发', '至少 1 个 PR 已合入'],
  'cross-platform': ['多端先驱', '已合入 PR 关联 Android 与 Desktop 两条赛道'],
  'multi-track': ['跨赛道共建', '已合入 PR 关联至少两条赛道'],
  'core-builder': ['核心共建', '至少 5 个 PR 已合入'],
}

function contributorBadges(contributor: Contributor): ContributorBadge[] {
  if (contributor.badges) return contributor.badges
  // Older deployed snapshots have counts but no linked track metadata.
  return [
    ...(contributor.mergedPrs >= 1 ? ['first-merge' as const] : []),
    ...(contributor.mergedPrs >= 5 ? ['core-builder' as const] : []),
  ]
}

interface LeaderboardAndReposProps {
  data: CommunitySnapshot
}

export function LeaderboardAndRepos({ data }: LeaderboardAndReposProps) {
  return (
    <Reveal>
      <section id="leaderboard" className="grid grid-cols-1 lg:grid-cols-2 gap-4">
        {/* 社区贡献者墙 */}
        <div
          className="p-6 rounded-2xl border shadow-soft space-y-4"
          style={{ backgroundColor: 'var(--surface)', borderColor: 'var(--border)' }}
        >
          <div className="flex items-center gap-2">
            <Users className="w-4 h-4" style={{ color: 'var(--accent)' }} />
            <h2 className="text-base font-semibold">社区贡献者徽章墙</h2>
          </div>

          <p className="text-xs" style={{ color: 'var(--fg-muted)' }}>徽章按已合入 PR 与明确关联的任务赛道自动计算。</p>
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
            {data.contributors.map((c) => (
              <a
                key={c.login}
                href={c.url}
                target="_blank"
                rel="noreferrer"
                className="min-w-0 p-3 rounded-xl border flex items-start gap-2.5 transition hover:opacity-85"
                style={{ backgroundColor: 'var(--surface-sub)', borderColor: 'var(--border)' }}
              >
                {c.avatarUrl ? (
                  <img
                    src={c.avatarUrl}
                    alt=""
                    className="w-7 h-7 rounded-full border shrink-0 object-cover"
                    style={{ borderColor: 'var(--border)' }}
                  />
                ) : (
                  <div
                    className="w-7 h-7 rounded-full border shrink-0 flex items-center justify-center text-xs font-mono"
                    style={{ borderColor: 'var(--border)' }}
                  >
                    {c.login.slice(0, 2).toUpperCase()}
                  </div>
                )}
                <div className="min-w-0 space-y-1.5">
                  <p className="font-medium text-xs sm:text-sm break-all">@{c.login}</p>
                  <p className="text-xs" style={{ color: 'var(--fg-muted)' }}>{c.mergedPrs} 个合入 PR · {c.commits} 次提交</p>
                  {c.tracks && c.tracks.length > 0 && (
                    <p className="text-xs" style={{ color: 'var(--fg-muted)' }}>
                      {c.tracks.map((key) => data.tracks.find((track) => track.key === key)?.name.split(' · ').at(-1) ?? key).join(' · ')}
                    </p>
                  )}
                  <div className="flex flex-wrap gap-1.5">
                    {contributorBadges(c).map((badge) => (
                      <span key={badge} title={badgeNames[badge][1]} className="inline-flex items-center gap-1 rounded-full border px-2 py-0.5 text-[11px]"
                        style={{ backgroundColor: 'var(--accent-soft)', color: 'var(--accent)', borderColor: 'var(--border)' }}>
                        <Award aria-hidden="true" className="w-3 h-3" />{badgeNames[badge][0]}
                      </span>
                    ))}
                  </div>
                </div>
              </a>
            ))}
          </div>
        </div>

        {/* 三仓生态与社区入口 */}
        <div
          className="p-6 rounded-2xl border shadow-soft space-y-4"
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
              className="block p-3.5 rounded-xl border transition hover:opacity-90"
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
              className="p-3.5 rounded-xl border"
              style={{ backgroundColor: 'var(--surface-sub)', borderColor: 'var(--border)' }}
            >
              <div className="flex items-center justify-between font-semibold text-sm">
                <span>2. oh-my-hita/official-plugins（筹建中）</span>
                <span
                  className="px-2 py-0.5 rounded-full text-[11px] font-mono border"
                  style={{ backgroundColor: 'var(--surface)', borderColor: 'var(--border)' }}
                >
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
              className="block p-3.5 rounded-xl border transition hover:opacity-90"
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
                className="px-3.5 py-1.5 rounded-full border font-medium transition hover:opacity-85"
                style={{ backgroundColor: 'var(--surface)', borderColor: 'var(--border-strong)', color: 'var(--fg)' }}
              >
                GitHub Discussions 讨论区
              </a>
              <a
                href={`${data.repoUrl}/releases`}
                target="_blank"
                rel="noreferrer"
                className="px-3.5 py-1.5 rounded-full border font-medium transition hover:opacity-85"
                style={{ backgroundColor: 'var(--surface)', borderColor: 'var(--border-strong)', color: 'var(--fg)' }}
              >
                全部 Releases 版本
              </a>
            </div>
          </div>
        </div>
      </section>
    </Reveal>
  )
}
