"use client";

import { keepPreviousData, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import {
  type ColumnDef, flexRender, getCoreRowModel, type RowSelectionState, type SortingState, useReactTable,
} from "@tanstack/react-table";
import { ArrowDown, ArrowUp, ChevronLeft, ChevronRight, Plus, Upload, Users } from "lucide-react";
import { useLocale, useTranslations } from "next-intl";
import { useEffect, useMemo, useState } from "react";
import { toast } from "sonner";
import { api } from "@/api/client";
import type { BulkUpdate, LeadPage, LeadStatus, LeadSummary } from "@/api/types";
import { LEAD_STATUSES } from "@/api/types";
import { Button } from "@/components/ui/button";
import { Card } from "@/components/ui/card";
import { Input, Select } from "@/components/ui/input";
import { EmptyState, PageHeader, Skeleton } from "@/components/ui/misc";
import { useCampaigns, useCan, useCurrentWorkspace, useMembers } from "@/features/shared/hooks";
import { Link, useRouter } from "@/i18n/navigation";
import { formatDate, formatMoney } from "@/lib/utils";
import { useWorkspaceStore } from "@/stores/workspace";
import { CreateLeadDialog } from "./create-lead-dialog";
import { StatusBadge } from "./status-badge";

const PAGE_SIZE = 50;

function useDebounced<T>(value: T, ms = 300): T {
  const [v, setV] = useState(value);
  useEffect(() => {
    const id = setTimeout(() => setV(value), ms);
    return () => clearTimeout(id);
  }, [value, ms]);
  return v;
}

export function LeadsTable() {
  const t = useTranslations("leads");
  const tc = useTranslations("common");
  const ts = useTranslations("status");
  const locale = useLocale();
  const router = useRouter();
  const queryClient = useQueryClient();
  const ws = useWorkspaceStore((s) => s.workspaceId);
  const workspace = useCurrentWorkspace();
  const can = useCan();
  const { data: members = [] } = useMembers();
  const { data: campaigns = [] } = useCampaigns();

  const [search, setSearch] = useState("");
  const [status, setStatus] = useState<LeadStatus | "">("");
  const [owner, setOwner] = useState("");
  const [archived, setArchived] = useState(false);
  const [page, setPage] = useState(0);
  const [sorting, setSorting] = useState<SortingState>([{ id: "createdAt", desc: true }]);
  const [selection, setSelection] = useState<RowSelectionState>({});
  const [creating, setCreating] = useState(false);
  const q = useDebounced(search);

  useEffect(() => { setPage(0); setSelection({}); }, [q, status, owner, archived, sorting]);

  const query = useQuery({
    queryKey: ["leads", ws, q, status, owner, archived, page, sorting],
    queryFn: () => api<LeadPage>("/leads", {
      query: {
        q, status, archived,
        ownerId: owner && owner !== "none" ? owner : undefined,
        unassigned: owner === "none" ? true : undefined,
        sort: sorting[0]?.id, dir: sorting[0]?.desc ? "desc" : "asc", page, size: PAGE_SIZE,
      },
    }),
    enabled: !!ws,
    placeholderData: keepPreviousData,
  });

  const memberName = useMemo(() => new Map(members.map((m) => [m.userId, m.fullName])), [members]);

  const columns = useMemo<ColumnDef<LeadSummary>[]>(() => [
    {
      id: "select",
      enableSorting: false,
      header: ({ table }) => (
        <input type="checkbox" aria-label="Select all" checked={table.getIsAllPageRowsSelected()}
               onChange={table.getToggleAllPageRowsSelectedHandler()} />
      ),
      cell: ({ row }) => (
        <input type="checkbox" aria-label="Select row" checked={row.getIsSelected()}
               onChange={row.getToggleSelectedHandler()} onClick={(e) => e.stopPropagation()} />
      ),
    },
    {
      id: "company", header: t("company"),
      cell: ({ row }) => (
        <div className="min-w-0">
          <Link href={`/leads/${row.original.id}`} className="font-medium hover:underline" onClick={(e) => e.stopPropagation()}>
            {row.original.companyName}
          </Link>
          {row.original.contactName ? <p className="truncate text-xs text-muted-foreground">{row.original.contactName}</p> : null}
        </div>
      ),
    },
    { id: "phone", header: t("phone"), enableSorting: false, cell: ({ row }) => <span className="tabular-nums">{row.original.phone ?? "—"}</span> },
    { id: "city", header: t("city"), cell: ({ row }) => row.original.city ?? "—" },
    { id: "status", header: t("status"), cell: ({ row }) => <StatusBadge status={row.original.status} doNotContact={row.original.doNotContact} /> },
    { id: "owner", header: t("owner"), enableSorting: false,
      cell: ({ row }) => row.original.ownerId ? memberName.get(row.original.ownerId) ?? "—" : <span className="text-muted-foreground">—</span> },
    { id: "value", header: t("value"),
      cell: ({ row }) => <span className="tabular-nums">{workspace ? formatMoney(row.original.estimatedValue, workspace.currency, locale) : ""}</span> },
    { id: "lastContactedAt", header: t("lastContacted"), cell: ({ row }) => formatDate(row.original.lastContactedAt, locale) },
  ], [t, memberName, workspace, locale]);

  const table = useReactTable({
    data: query.data?.items ?? [],
    columns,
    getRowId: (r) => r.id,
    state: { sorting, rowSelection: selection },
    onSortingChange: setSorting,
    onRowSelectionChange: setSelection,
    manualSorting: true,
    manualPagination: true,
    enableSortingRemoval: false,
    getCoreRowModel: getCoreRowModel(),
  });

  const selectedIds = Object.keys(selection).filter((k) => selection[k]);
  const total = query.data?.total ?? 0;
  const pages = Math.max(1, Math.ceil(total / PAGE_SIZE));

  const bulk = useMutation({
    mutationFn: (body: BulkUpdate) => api<{ updated: number }>("/leads/bulk", { method: "POST", body }),
    onSuccess: () => { setSelection({}); queryClient.invalidateQueries({ queryKey: ["leads"] }); toast.success(tc("saved")); },
    onError: (e) => toast.error((e as Error).message),
  });
  const enqueue = useMutation({
    mutationFn: (campaignId: string) =>
      api<{ added: number }>(`/campaigns/${campaignId}/queue`, { method: "POST", body: { leadIds: selectedIds } }),
    onSuccess: (r) => { setSelection({}); toast.success(t("addedToCampaign", { count: r.added })); },
    onError: (e) => toast.error((e as Error).message),
  });

  return (
    <div>
      <PageHeader title={t("title")}>
        {can.editLeads ? (
          <>
            <Button variant="outline" asChild><Link href="/leads/import"><Upload /> {t("import")}</Link></Button>
            <Button onClick={() => setCreating(true)}><Plus /> {t("new")}</Button>
          </>
        ) : null}
      </PageHeader>

      <div className="mb-3 flex flex-wrap items-center gap-2">
        <Input className="max-w-sm" type="search" placeholder={t("searchPlaceholder")} aria-label={tc("search")}
               value={search} onChange={(e) => setSearch(e.target.value)} />
        <Select className="w-auto" aria-label={t("status")} value={status} onChange={(e) => setStatus(e.target.value as LeadStatus | "")}>
          <option value="">{t("allStatuses")}</option>
          {LEAD_STATUSES.map((s) => <option key={s} value={s}>{ts(s)}</option>)}
        </Select>
        <Select className="w-auto" aria-label={t("owner")} value={owner} onChange={(e) => setOwner(e.target.value)}>
          <option value="">{t("allOwners")}</option>
          <option value="none">{tc("unassigned")}</option>
          {members.map((m) => <option key={m.userId} value={m.userId}>{m.fullName}</option>)}
        </Select>
        <label className="flex items-center gap-1.5 text-sm text-muted-foreground">
          <input type="checkbox" checked={archived} onChange={(e) => setArchived(e.target.checked)} /> {t("showArchived")}
        </label>
      </div>

      {selectedIds.length > 0 ? (
        <div className="mb-3 flex flex-wrap items-center gap-2 rounded-md border bg-accent px-3 py-2 text-sm">
          <span className="font-medium">{tc("selected", { count: selectedIds.length })}</span>
          {can.manageCampaigns && campaigns.length > 0 ? (
            <Select className="h-8 w-auto" aria-label={t("addToCampaign")} value=""
                    onChange={(e) => e.target.value && enqueue.mutate(e.target.value)}>
              <option value="">{t("addToCampaign")}…</option>
              {campaigns.filter((c) => c.status !== "COMPLETED").map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
            </Select>
          ) : null}
          {can.assignLeads ? (
            <Select className="h-8 w-auto" aria-label={t("assign")} value=""
                    onChange={(e) => e.target.value && bulk.mutate({ leadIds: selectedIds, action: "ASSIGN", ownerId: e.target.value })}>
              <option value="">{t("assign")}…</option>
              {members.filter((m) => m.role !== "VIEWER").map((m) => <option key={m.userId} value={m.userId}>{m.fullName}</option>)}
            </Select>
          ) : null}
          <Select className="h-8 w-auto" aria-label={t("status")} value=""
                  onChange={(e) => e.target.value && bulk.mutate({ leadIds: selectedIds, action: "SET_STATUS", status: e.target.value as LeadStatus })}>
            <option value="">{t("status")}…</option>
            {LEAD_STATUSES.map((s) => <option key={s} value={s}>{ts(s)}</option>)}
          </Select>
          {can.manageCampaigns ? (
            <Button size="sm" variant="outline"
                    onClick={() => bulk.mutate({ leadIds: selectedIds, action: archived ? "UNARCHIVE" : "ARCHIVE" })}>
              {archived ? t("unarchive") : t("archive")}
            </Button>
          ) : null}
        </div>
      ) : null}

      <Card className="overflow-hidden">
        {query.isPending ? (
          <div className="space-y-2 p-4">{Array.from({ length: 8 }, (_, i) => <Skeleton key={i} className="h-8" />)}</div>
        ) : total === 0 ? (
          <EmptyState icon={<Users />} title={t("empty")} />
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-sm">
              <thead className="bg-muted/50 text-left text-xs text-muted-foreground">
                {table.getHeaderGroups().map((hg) => (
                  <tr key={hg.id}>
                    {hg.headers.map((h) => {
                      const sorted = h.column.getIsSorted();
                      return (
                        <th key={h.id} className="whitespace-nowrap px-3 py-2 font-medium"
                            aria-sort={sorted ? (sorted === "asc" ? "ascending" : "descending") : undefined}>
                          {h.column.getCanSort() ? (
                            <button type="button" className="inline-flex items-center gap-1 hover:text-foreground"
                                    onClick={h.column.getToggleSortingHandler()}>
                              {flexRender(h.column.columnDef.header, h.getContext())}
                              {sorted === "asc" ? <ArrowUp className="size-3" /> : sorted === "desc" ? <ArrowDown className="size-3" /> : null}
                            </button>
                          ) : flexRender(h.column.columnDef.header, h.getContext())}
                        </th>
                      );
                    })}
                  </tr>
                ))}
              </thead>
              <tbody>
                {table.getRowModel().rows.map((row) => (
                  <tr key={row.id} className="cursor-pointer border-t hover:bg-muted/40 data-[selected=true]:bg-accent"
                      data-selected={row.getIsSelected()} onClick={() => router.push(`/leads/${row.original.id}`)}>
                    {row.getVisibleCells().map((cell) => (
                      <td key={cell.id} className="max-w-64 px-3 py-2 align-middle">
                        {flexRender(cell.column.columnDef.cell, cell.getContext())}
                      </td>
                    ))}
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        {total > 0 ? (
          <div className="flex items-center justify-between border-t px-3 py-2 text-xs text-muted-foreground">
            <span>{total} lead</span>
            <div className="flex items-center gap-2">
              <span>{tc("page", { page: page + 1, pages })}</span>
              <Button variant="ghost" size="icon" aria-label={tc("back")} disabled={page === 0} onClick={() => setPage(page - 1)}><ChevronLeft /></Button>
              <Button variant="ghost" size="icon" aria-label={tc("next")} disabled={page + 1 >= pages} onClick={() => setPage(page + 1)}><ChevronRight /></Button>
            </div>
          </div>
        ) : null}
      </Card>

      <CreateLeadDialog open={creating} onOpenChange={setCreating} />
    </div>
  );
}
