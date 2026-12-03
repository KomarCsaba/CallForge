import { CampaignDetail } from "@/features/campaigns/campaign-detail";

export default async function CampaignPage({ params }: PageProps<"/[locale]/campaigns/[id]">) {
  const { id } = await params;
  return <CampaignDetail id={id} />;
}
