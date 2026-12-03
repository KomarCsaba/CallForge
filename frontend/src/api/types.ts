// Aliases over the types generated from the backend's OpenAPI document (npm run api:types).
import type { components } from "./schema";

type S = components["schemas"];

export type UserSummary = S["UserSummary"];
export type WorkspaceSummary = S["WorkspaceSummary"];
export type MeResponse = S["MeResponse"];
export type MemberSummary = S["MemberSummary"];
export type WorkspaceRole = WorkspaceSummary["role"];
export type LeadSummary = S["LeadSummary"];
export type LeadPage = S["PageLeadSummary"];
export type LeadDetails = S["LeadDetails"];
export type LeadStatus = LeadDetails["status"];
export type CreateLead = S["CreateLead"];
export type UpdateLead = S["UpdateLead"];
export type ContactView = S["ContactView"];
export type PhoneView = S["PhoneView"];
export type BulkUpdate = S["BulkUpdate"];
export type ImportPreview = S["Preview"];
export type ImportResult = S["Result"];
export type CampaignView = S["CampaignView"];
export type CampaignCommand = S["CampaignCommand"];
export type CampaignStatus = CampaignView["status"];
export type OutcomeView = S["OutcomeView"];
export type OutcomeDefinition = S["OutcomeDefinition"];
export type SessionView = S["SessionView"];
export type NextLeadResponse = S["NextLeadResponse"];
export type NextLead = S["NextLead"];
export type CallView = S["CallView"];
export type QueueStats = S["QueueStats"];
export type TaskView = S["TaskView"];
export type UpcomingTasks = S["UpcomingTasks"];
export type TaskType = TaskView["type"];
export type Dashboard = S["Dashboard"];
export type CampaignAnalytics = S["CampaignAnalytics"];
export type PipelineView = S["PipelineView"];
export type StageView = S["StageView"];
export type StageKind = StageView["kind"];
export type DealView = S["DealView"];
export type DealDetails = S["DealDetails"];
export type SaveDeal = S["SaveDeal"];
export type CreateDeal = S["CreateDeal"];
export type SavePipeline = S["SavePipeline"];
export type ScriptSummary = S["ScriptSummary"];
export type ScriptDetails = S["ScriptDetails"];
export type ScriptContent = S["ScriptContent"];
export type ScriptStep = S["Step"];
export type ScriptResponse = S["Response"];
export type ScriptVersionView = S["ScriptVersionView"];
export type CallScript = S["CallScript"];
export type VersionStats = S["VersionStats"];
export type SaveScript = S["SaveScript"];
export type ObjectionView = S["ObjectionView"];
export type SaveObjection = S["SaveObjection"];
export type ProposalSummary = S["ProposalSummary"];
export type ProposalDetails = S["ProposalDetails"];
export type ProposalStatus = ProposalSummary["status"];
export type ProposalDraft = S["Draft"];
export type ProposalItem = S["Item"];
export type PublicProposal = S["PublicProposal"];
export type ProposalSnapshot = S["Snapshot"];
export type BrandingView = S["BrandingView"];
export const PROPOSAL_STATUSES: ProposalStatus[] = ["DRAFT", "SENT", "VIEWED", "ACCEPTED", "REJECTED"];

export const LEAD_STATUSES: LeadStatus[] = [
  "NEW", "ATTEMPTED", "CONTACTED", "INTERESTED", "PROPOSAL_REQUESTED", "WON", "LOST", "DISQUALIFIED",
];
export const ROLES: WorkspaceRole[] = ["OWNER", "ADMIN", "MANAGER", "SALES_REP", "VIEWER"];
export const IMPORT_FIELDS = [
  "COMPANY_NAME", "CONTACT_NAME", "JOB_TITLE", "EMAIL", "PHONE", "PHONE_2", "WEBSITE", "CITY", "ADDRESS",
  "COUNTRY", "INDUSTRY", "ESTIMATED_VALUE", "NOTES",
] as const;
export type ImportField = (typeof IMPORT_FIELDS)[number];
export type SecurityStatus = S["SecurityStatus"];
export type TotpSetup = S["TotpSetup"];
export type AuditEntry = S["AuditEntry"];
export type AuditPage = S["PageAuditEntry"];
export type NotificationView = S["NotificationView"];
export type NotificationPage = S["PageNotificationView"];
export type AutomationRule = S["RuleView"];
export type SaveAutomationRule = S["SaveRule"];
export type AutomationCondition = S["Condition"];
export type AutomationAction = S["Action"];
export type AutomationRun = S["RunView"];
export type AutomationRunPage = S["PageRunView"];
export type AutomationTrigger = AutomationRule["trigger"];
export type AutomationOperator = AutomationCondition["op"];
export type AutomationActionType = AutomationAction["type"];
export type AutomationRunStatus = AutomationRun["status"];
export type PlatformOverview = S["Overview"];
export type PlatformWorkspace = S["WorkspaceRow"];
export type PlatformWorkspacePage = S["PageWorkspaceRow"];
export type PlatformWorkspaceDetails = S["WorkspaceDetails"];
export type PlatformUser = S["UserRow"];
export type PlatformUserPage = S["PageUserRow"];
export type PlatformHealth = S["Health"];
export type PlatformOperatorAction = S["OperatorAction"];
export type PlatformOperatorLog = S["PageOperatorAction"];
export type FeatureFlag = S["FlagView"];
export type FeatureKey = FeatureFlag["key"];
export type SupportTicket = S["TicketView"];
export type SupportTicketPage = S["PageTicketView"];
export type NewSupportTicket = S["NewTicket"];
export type TicketCategory = SupportTicket["category"];
export type TicketStatus = SupportTicket["status"];
export const FEATURE_KEYS: FeatureKey[] = ["AUTOMATIONS", "PROPOSALS", "EMAIL", "LEAD_DISCOVERY", "CLOUD_CALLING", "AI_ASSISTANT", "BILLING"];
export const TICKET_CATEGORIES: TicketCategory[] = ["BUG", "QUESTION", "FEEDBACK", "ABUSE"];
export const TICKET_STATUSES: TicketStatus[] = ["OPEN", "IN_PROGRESS", "RESOLVED"];
export type EmailStatus = S["EmailStatus"];
export type EmailTemplate = S["TemplateView"];
export type SaveEmailTemplate = S["SaveTemplate"];
export type EmailCompose = S["Compose"];
export type EmailMessage = S["MessageView"];
export type MailProviderType = EmailStatus["account"] extends infer A ? A extends { provider: infer P } ? P : never : never;
export type DiscoveryStatus = S["DiscoveryStatus"];
export type DiscoverySearchRequest = S["SearchRequest"];
export type DiscoverySearch = S["SearchView"];
export type DiscoverySearchSummary = S["SearchSummary"];
export type DiscoveryResult = S["ResultView"];
export type DiscoverySegment = DiscoveryResult["segment"];
export type WebsiteCheck = S["WebsiteCheckView"];
export type DiscoveryImportResult = S["ImportResult"];
/** The analysis stored with a website check (see WebsiteAnalyzer.Result on the server). */
export interface WebsiteAnalysis {
  reachable: boolean; finalUrl?: string; httpStatus?: number; https: boolean; httpsRedirect?: boolean; responseMs?: number;
  pageBytes?: number; title?: string; description?: string; generator?: string; copyrightYear?: number; jqueryVersion?: string;
  certificateExpiresAt?: string; score: number; issues: { code: string; severity: "HIGH" | "MEDIUM" | "LOW" }[];
}
