export type TrackKey = 'android' | 'desktop' | 'tooling' | 'campus'
export type DifficultyKey = 'good-first' | 'standard' | 'advanced'
export type TaskStatusKey = 'available' | 'claimed' | 'done' | 'blocked'

export interface Assignee {
  login: string
  avatarUrl: string
  url: string
}

export interface CommunityTask {
  number: number
  repo?: string
  repoShort?: string
  kind?: 'task' | 'bug'
  title: string
  rawTitle: string
  url: string
  commentUrl: string
  state: 'open' | 'closed'
  status: TaskStatusKey
  statusLabel: string
  track: TrackKey
  trackLabel: string
  difficulty: DifficultyKey
  difficultyLabel: string
  module: string
  summary: string
  goal: string
  entries: string[]
  checklist: string[]
  verifyCmd: string
  labels: string[]
  assignees: Assignee[]
  comments: number
  createdAt: string
  updatedAt: string
}

export interface RoadmapStage {
  id: string
  tag: string
  title: string
  status: string
  description: string
  done: number
  total: number
}

export interface TrackSummary {
  key: TrackKey
  name: string
  description: string
  total: number
  available: number
  claimed: number
  done: number
}

export interface Contributor {
  login: string
  avatarUrl: string
  url: string
  commits: number
  mergedPrs: number
}

export interface CommunitySnapshot {
  generatedAt: string
  repo: string
  repoUrl: string
  discussionsUrl: string
  registryUrl: string
  roadmapIssue: {
    number: number
    title: string
    url: string
    state: string
    updatedAt?: string
  }
  latestRelease: {
    version: string
    tag: string
    url: string
    mirrorUrl: string
    publishedAt?: string | null
  }
  metrics: {
    totalTasks: number
    available: number
    claimed: number
    done: number
    goodFirstAvailable: number
    hostApiVersion: number
    desktopApiVersion: number
  }
  stages: RoadmapStage[]
  tracks: TrackSummary[]
  tasks: CommunityTask[]
  contributors: Contributor[]
}
