import { ScriptEditor } from "@/features/scripts/script-editor";

export const metadata = { title: "Script" };

export default async function ScriptPage({ params }: PageProps<"/[locale]/scripts/[id]">) {
  const { id } = await params;
  return <ScriptEditor id={id} />;
}
