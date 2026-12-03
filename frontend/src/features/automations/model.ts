import type {
  AutomationActionType, AutomationOperator, AutomationTrigger, SaveAutomationRule,
} from "@/api/types";

/** Mirror of the backend's TriggerType fields; used to offer only valid condition fields. */
export type FieldKind = "outcome" | "boolean" | "campaign" | "member" | "leadStatus" | "stage" | "dealStatus" | "number";

export const TRIGGER_FIELDS: Record<AutomationTrigger, Record<string, FieldKind>> = {
  CALL_COMPLETED: {
    outcomeCode: "outcome", positive: "boolean", reachedContact: "boolean", campaignId: "campaign",
    actorId: "member", ownerId: "member", leadStatus: "leadStatus",
  },
  DEAL_STAGE_CHANGED: {
    stageId: "stage", fromStageId: "stage", status: "dealStatus", value: "number", ownerId: "member", actorId: "member",
  },
  PROPOSAL_VIEWED: { ownerId: "member" },
  PROPOSAL_ACCEPTED: { netTotal: "number", ownerId: "member" },
  PROPOSAL_REJECTED: { ownerId: "member" },
  LEADS_ASSIGNED: { ownerId: "member", actorId: "member", count: "number" },
};

export const TRIGGERS = Object.keys(TRIGGER_FIELDS) as AutomationTrigger[];
export const ACTION_TYPES: AutomationActionType[] = ["CREATE_TASK", "SET_LEAD_STATUS", "SET_LEAD_PRIORITY", "ADD_TO_CAMPAIGN", "NOTIFY"];
export const DEAL_STATUSES = ["OPEN", "WON", "LOST"] as const;

export function operatorsFor(kind: FieldKind): AutomationOperator[] {
  switch (kind) {
    case "boolean": return ["IS_TRUE", "IS_FALSE"];
    case "number": return ["GREATER_THAN", "LESS_THAN", "EQUALS", "IS_SET"];
    default: return ["EQUALS", "NOT_EQUALS", "IN", "IS_SET"];
  }
}

export function needsValue(op: AutomationOperator) {
  return op !== "IS_TRUE" && op !== "IS_FALSE" && op !== "IS_SET";
}

export function defaultParams(type: AutomationActionType): Record<string, string> {
  switch (type) {
    case "CREATE_TASK": return { title: "", taskType: "FOLLOW_UP", dueInHours: "24", assignee: "owner" };
    case "SET_LEAD_STATUS": return { status: "INTERESTED" };
    case "SET_LEAD_PRIORITY": return { priority: "2" };
    case "ADD_TO_CAMPAIGN": return { campaignId: "" };
    case "NOTIFY": return { recipient: "owner", message: "" };
  }
}

export type TemplateKey = "positiveCall" | "proposalViewed" | "proposalAccepted" | "leadAssigned";

/** Ready-made rules; titles and messages come from the translations. */
export function template(key: TemplateKey, text: (k: string) => string): SaveAutomationRule {
  const base = { name: text(`${key}_name`), description: text(`${key}_description`), enabled: true };
  switch (key) {
    case "positiveCall":
      return { ...base, trigger: "CALL_COMPLETED", conditions: [{ field: "positive", op: "IS_TRUE" }],
        actions: [{ type: "CREATE_TASK", params: { title: text("positiveCall_task"), taskType: "FOLLOW_UP", dueInHours: "24", assignee: "actor" } },
          { type: "SET_LEAD_PRIORITY", params: { priority: "2" } }] };
    case "proposalViewed":
      return { ...base, trigger: "PROPOSAL_VIEWED", conditions: [],
        actions: [{ type: "NOTIFY", params: { recipient: "owner", message: text("proposalViewed_message") } },
          { type: "CREATE_TASK", params: { title: text("proposalViewed_task"), taskType: "CALLBACK", dueInHours: "4", assignee: "owner" } }] };
    case "proposalAccepted":
      return { ...base, trigger: "PROPOSAL_ACCEPTED", conditions: [],
        actions: [{ type: "SET_LEAD_STATUS", params: { status: "WON" } },
          { type: "CREATE_TASK", params: { title: text("proposalAccepted_task"), taskType: "TODO", dueInHours: "24", assignee: "owner" } }] };
    case "leadAssigned":
      return { ...base, trigger: "LEADS_ASSIGNED", conditions: [],
        actions: [{ type: "CREATE_TASK", params: { title: text("leadAssigned_task"), taskType: "CALLBACK", dueInHours: "24", assignee: "owner" } }] };
  }
}

export const TEMPLATES: TemplateKey[] = ["positiveCall", "proposalViewed", "proposalAccepted", "leadAssigned"];
