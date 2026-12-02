import { useEffect, useMemo, useState } from 'react'
import { HeroMetrics } from './components/HeroMetrics'
import { LeaderboardAndRepos } from './components/LeaderboardAndRepos'
import { Navbar } from './components/Navbar'
import { RoadmapSection } from './components/RoadmapSection'
import { TaskBoard } from './components/TaskBoard'
import { TaskDrawer } from './components/TaskDrawer'
import type { CommunitySnapshot, CommunityTask, TaskStatusKey, TrackKey } from './types'
import { buildAgentPrompt } from './utils/agentPrompt'

export function App() {
  const [data, setData] = useState<CommunitySnapshot | null>(null)
  const [error, setError] = useState<string | null>(null)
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
    const dataUrl = `${import.meta.env.BASE_URL}data/community-data.json`
    fetch(dataUrl)
      .then((res) => {
        if (!res.ok) throw new Error(`HTTP ${res.status}`)
        return res.json() as Promise<CommunitySnapshot>
      })
      .then((json) => setData(json))
      .catch((err: Error) => setError(`加载社区数据失败：${err.message}`))
  }, [])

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
    const prompt = buildAgentPrompt(task, data?.repo || 'kajimi16/OH-MY-HITA')
    copyText(prompt, `已复制 #${task.number} AI Agent 完整任务包！可直接粘贴给编程代理`)
  }

  const filteredTasks = useMemo(() => {
    if (!data) return []
    const q = query.trim().toLowerCase()
    return data.tasks.filter((t) => {
      if (track !== 'all' && t.track !== track) return false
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
  }, [data, track, status, onlyGoodFirst, query])

  if (error) {
    return (
      <div className="min-h-screen flex items-center justify-center p-6 text-center">
        <div
          className="max-w-md p-6 rounded-xl border space-y-2"
          style={{ backgroundColor: 'var(--surface)', borderColor: 'var(--border)' }}
        >
          <h1 className="text-base font-semibold">无法加载任务大厅数据</h1>
          <p className="text-xs" style={{ color: 'var(--fg-muted)' }}>{error}</p>
        </div>
      </div>
    )
  }

  if (!data) {
    return (
      <div className="min-h-screen flex items-center justify-center p-6 text-xs" style={{ color: 'var(--fg-muted)' }}>
        正在加载 OH-MY-HITA 社区任务快照...
      </div>
    )
  }

  return (
    <div className="min-h-screen flex flex-col">
      <Navbar
        data={data}
        dark={dark}
        onToggleDark={() => setDark((d) => !d)}
        onCopyCli={() =>
          copyText(
            'python scripts/hita_tasks.py list',
            '已复制终端查询命令：python scripts/hita_tasks.py list',
          )
        }
      />

      <main className="flex-1 max-w-6xl w-full mx-auto px-4 sm:px-6 py-6 space-y-6">
        <HeroMetrics data={data} />
        <RoadmapSection
          data={data}
          activeTrack={track}
          onSelectTrack={(tr) => {
            setTrack(tr)
            document.getElementById('tasks')?.scrollIntoView({ behavior: 'smooth' })
          }}
        />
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
        <LeaderboardAndRepos data={data} />
      </main>

      <footer
        className="border-t py-4 px-4 text-center text-xs"
        style={{ borderColor: 'var(--border)', color: 'var(--fg-muted)' }}
      >
        OH-MY-HITA（MIT License） · 数据自动同步自 GitHub Issues &amp; Releases · 支持人类与 AI 编码代理协同共创
      </footer>

      <TaskDrawer
        task={selectedTask}
        onClose={() => setSelectedTask(null)}
        onClaimAndOpen={handleClaimAndOpen}
        onCopyPrompt={handleCopyPrompt}
        onCopyText={copyText}
      />

      {toast && (
        <div
          className="fixed bottom-5 right-5 z-50 px-4 py-2.5 rounded-lg border text-xs font-medium shadow-lg"
          style={{
            backgroundColor: 'var(--surface)',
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
