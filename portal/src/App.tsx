import { useEffect, useMemo, useState } from 'react'
import { Footer } from './components/Footer'
import { HeroMetrics } from './components/HeroMetrics'
import { LeaderboardAndRepos } from './components/LeaderboardAndRepos'
import { Navbar } from './components/Navbar'
import { RoadmapSection } from './components/RoadmapSection'
import { SplashScreen } from './components/SplashScreen'
import { TaskBoard } from './components/TaskBoard'
import { TaskDrawer } from './components/TaskDrawer'
import { HomeView } from './components/home/HomeView'
import { PluginsView } from './components/plugins/PluginsView'
import type {
  CommunitySnapshot,
  CommunityTask,
  PluginsSnapshot,
  RouteView,
  TaskStatusKey,
  TrackKey,
} from './types'
import { buildAgentPrompt } from './utils/agentPrompt'

function parseRouteFromHash(): RouteView {
  if (typeof window === 'undefined') return 'home'
  const hash = window.location.hash.toLowerCase()
  if (hash.startsWith('#/plugins')) return 'plugins'
  if (hash.startsWith('#/tasks')) return 'tasks'
  return 'home'
}

export function App() {
  const [view, setView] = useState<RouteView>(() => parseRouteFromHash())
  const [community, setCommunity] = useState<CommunitySnapshot | null>(null)
  const [communityError, setCommunityError] = useState<string | null>(null)
  const [plugins, setPlugins] = useState<PluginsSnapshot | null>(null)

  const [dark, setDark] = useState<boolean>(() => {
    try {
      return localStorage.getItem('ohmyhita_portal_theme') === 'dark'
    } catch {
      return false
    }
  })

  const [track, setTrack] = useState<TrackKey | 'all'>('all')
  const [status, setStatus] = useState<TaskStatusKey | 'all'>('available')
  const [onlyGoodFirst, setOnlyGoodFirst] = useState(false)
  const [query, setQuery] = useState('')
  const [selectedTask, setSelectedTask] = useState<CommunityTask | null>(null)
  const [toast, setToast] = useState<string | null>(null)

  useEffect(() => {
    document.documentElement.classList.toggle('dark', dark)
    try {
      localStorage.setItem('ohmyhita_portal_theme', dark ? 'dark' : 'light')
    } catch {
      // ignore storage errors
    }
  }, [dark])

  useEffect(() => {
    const handleHashChange = () => {
      const next = parseRouteFromHash()
      setView(next)
    }
    window.addEventListener('hashchange', handleHashChange)
    return () => window.removeEventListener('hashchange', handleHashChange)
  }, [])

  useEffect(() => {
    const communityUrl = `${import.meta.env.BASE_URL}data/community-data.json`
    const pluginsUrl = `${import.meta.env.BASE_URL}data/plugins-data.json`

    fetch(communityUrl)
      .then((res) => {
        if (!res.ok) throw new Error(`HTTP ${res.status}`)
        return res.json() as Promise<CommunitySnapshot>
      })
      .then((json) => setCommunity(json))
      .catch((err: Error) => setCommunityError(`加载社区数据失败：${err.message}`))

    fetch(pluginsUrl)
      .then((res) => {
        if (!res.ok) throw new Error(`HTTP ${res.status}`)
        return res.json() as Promise<PluginsSnapshot>
      })
      .then((json) => setPlugins(json))
      .catch(() => {
        // 插件快照失败时首页仍可降级展示静态文案
      })
  }, [])

  const navigate = (next: RouteView) => {
    setView(next)
    const targetHash = next === 'home' ? '#/' : `#/${next}`
    if (window.location.hash !== targetHash) {
      window.history.pushState(null, '', targetHash)
    }
    window.scrollTo({ top: 0, behavior: 'smooth' })
  }

  const navigateToTasks = (presetTrack?: TrackKey) => {
    if (presetTrack) {
      setTrack(presetTrack)
      setStatus('available')
    }
    navigate('tasks')
  }

  const showToast = (msg: string) => {
    setToast(msg)
    window.setTimeout(() => {
      setToast((prev) => (prev === msg ? null : prev))
    }, 2800)
  }

  const copyText = (text: string, msg: string) => {
    if (navigator.clipboard?.writeText) {
      navigator.clipboard.writeText(text).catch(() => {})
    }
    showToast(msg)
  }

  const handleClaimAndOpen = (task: CommunityTask) => {
    copyText('/认领', `已复制“/认领”！正在打开 Issue #${task.number} 评论区，直接粘贴发送即可`)
    window.open(task.commentUrl, '_blank', 'noopener,noreferrer')
  }

  const handleCopyPrompt = (task: CommunityTask) => {
    const prompt = buildAgentPrompt(task, task.repo || community?.repo || 'kajimi16/OH-MY-HITA')
    copyText(prompt, `已复制 #${task.number} AI Agent 完整任务包！可直接粘贴给编程代理`)
  }

  const filteredTasks = useMemo(() => {
    if (!community) return []
    const q = query.trim().toLowerCase()
    return community.tasks.filter((t) => {
      if (track !== 'all' && (t.track === 'campus' ? 'ecosystem' : t.track) !== track) return false
      if (status !== 'all' && t.status !== status) return false
      if (onlyGoodFirst && t.difficulty !== 'good-first') return false
      if (q) {
        const haystack = [
          `#${t.number}`,
          t.title,
          t.summary,
          t.trackLabel,
          ...t.entries,
          ...t.labels,
        ]
          .join(' ')
          .toLowerCase()
        if (!haystack.includes(q)) return false
      }
      return true
    })
  }, [community, track, status, onlyGoodFirst, query])

  return (
    <div className="min-h-screen flex flex-col">
      <SplashScreen />

      <Navbar
        view={view}
        onNavigate={navigate}
        data={community}
        dark={dark}
        onToggleDark={() => setDark((d) => !d)}
        onCopyCli={() =>
          copyText(
            'python scripts/hita_tasks.py list',
            '已复制终端查询命令：python scripts/hita_tasks.py list',
          )
        }
      />

      <main className="flex-1">
        {view === 'home' && (
          <HomeView
            community={community}
            plugins={plugins}
            onGoPlugins={() => navigate('plugins')}
            onGoTasks={navigateToTasks}
            onCopyText={copyText}
          />
        )}

        {view === 'plugins' && (
          <PluginsView
            pluginsData={plugins ?? community?.pluginCatalog ?? null}
            onGoTasks={() => navigate('tasks')}
            onCopyText={copyText}
          />
        )}

        {view === 'tasks' && (
          <div className="max-w-6xl w-full mx-auto px-5 sm:px-8 py-12 sm:py-16 space-y-12">
            {communityError ? (
              <div
                className="max-w-md mx-auto my-16 p-6 rounded-2xl border text-center space-y-2"
                style={{ backgroundColor: 'var(--surface)', borderColor: 'var(--border)' }}
              >
                <h1 className="text-base font-semibold">无法加载任务大厅数据</h1>
                <p className="text-xs" style={{ color: 'var(--fg-muted)' }}>
                  {communityError}
                </p>
              </div>
            ) : !community ? (
              <div className="py-24 text-center text-xs" style={{ color: 'var(--fg-muted)' }}>
                正在加载 OH-MY-HITA 社区任务快照...
              </div>
            ) : (
              <>
                <HeroMetrics data={community} />
                <RoadmapSection data={community} />
                <TaskBoard
                  tasks={filteredTasks}
                  track={track}
                  onTrackChange={setTrack}
                  status={status}
                  onStatusChange={setStatus}
                  onlyGoodFirst={onlyGoodFirst}
                  onToggleGoodFirst={() => setOnlyGoodFirst((v) => !v)}
                  query={query}
                  onQueryChange={setQuery}
                  onOpenTask={setSelectedTask}
                  onCopyPrompt={handleCopyPrompt}
                />
                <LeaderboardAndRepos data={community} />
              </>
            )}
          </div>
        )}
      </main>

      <Footer onNavigate={navigate} />

      <TaskDrawer
        task={selectedTask}
        onClose={() => setSelectedTask(null)}
        onClaimAndOpen={handleClaimAndOpen}
        onCopyPrompt={handleCopyPrompt}
        onCopyText={copyText}
      />

      {toast && (
        <div
          className="fixed bottom-5 right-5 z-50 px-4 py-2.5 rounded-xl border text-xs font-medium shadow-device"
          style={{
            backgroundColor: 'var(--surface-elevated)',
            borderColor: 'var(--accent)',
            color: 'var(--fg)',
          }}
        >
          {toast}
        </div>
      )}
    </div>
  )
}

export default App
