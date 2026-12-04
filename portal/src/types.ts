export type RouteView = 'home' | 'plugins' | 'tasks'

export type TrackKey = 'android' | 'desktop' | 'tooling' | 'ecosystem' | 'portal'
export type SnapshotTrackKey = TrackKey | 'campus'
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
  track: SnapshotTrackKey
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
  tracks?: Array<{ key: TrackKey; label: string; done: number; total: number }>
}

export interface TrackSummary {
  key: SnapshotTrackKey
  name: string
  description: string
  total: number
  available: number
  claimed: number
  done: number
}

export type ContributorBadge = 'first-merge' | 'cross-platform' | 'multi-track' | 'core-builder'

export interface Contributor {
  login: string
  avatarUrl: string
  url: string
  commits: number
  mergedPrs: number
  badges?: ContributorBadge[]
  tracks?: SnapshotTrackKey[]
}

export interface LatestRelease {
  version: string
  tag: string
  url: string
  mirrorUrl: string
  publishedAt?: string | null
  packageName?: string
  apkName?: string
  apkSizeBytes?: number | null
  apkSha256?: string | null
  notes?: string
}

export interface DesktopDownloads {
  workflowUrl: string
  assets: Array<{
    platform: 'linux' | 'windows' | 'macos'
    label: string
    url: string
    source: 'release' | 'ci'
  }>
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
  latestRelease: LatestRelease
  desktopDownloads?: DesktopDownloads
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
  pluginCatalog?: PluginsSnapshot
}

export interface PluginDependency {
  capability?: string
  id?: string
  version?: string
  optional?: boolean
  required?: boolean
  reason?: string
}

export interface PluginMainTab {
  id: string
  title: string
  order: number
  iconAsset?: string
}

export type TrustTier = 'official' | 'verified' | 'community'
export type PluginChannel = 'dex' | 'ui' | 'apk' | 'jar'

export interface PluginItem {
  id: string
  name: string
  version: string
  description: string
  type: PluginChannel
  channel?: PluginChannel
  tier: 'T1' | 'T2' | 'T3' | null
  platform?: 'android' | 'desktop'
  source?: 'registry' | 'sample'
  trustTier?: TrustTier
  minHostApi: number | null
  requiresApi: number | null
  minHostVersion?: string | null
  composeVersion?: string | null
  entryClass?: string | null
  size: number
  sha256?: string | null
  downloadUrl?: string
  tags: string[]
  provides: string[]
  capabilities?: string[]
  dependencies: PluginDependency[]
  mainTabs?: PluginMainTab[]
  repo: string
  author: string
  monorepoDir?: string | null
}

export interface PresetPluginRef {
  id: string
  kind: 'dex' | 'ui'
  required?: boolean
}

export interface PresetItem {
  id: string
  name: string
  version: string
  source: string
  description: string
  family?: string | null
  shell?: string | null
  minHostApi: number
  repo: string
  tags: string[]
  plugins: PresetPluginRef[]
  tabs: PluginMainTab[]
}

export interface PluginsSnapshot {
  generatedAt: string
  registryRepo: string
  officialPluginsRepo: string
  summary: {
    total: number
    androidCount?: number
    t1Count: number
    t2Count: number
    t3Count?: number
    desktopCount?: number
    desktopRegistryCount?: number
    desktopSampleCount?: number
    trustCounts?: Record<TrustTier, number>
    presetCount: number
    presetNames?: string[]
    hostApiVersion: number
    desktopApiVersion: number
  }
  t1Plugins: PluginItem[]
  t2Plugins: PluginItem[]
  extraPlugins?: PluginItem[]
  desktopPlugins?: PluginItem[]
  presets: PresetItem[]
}
