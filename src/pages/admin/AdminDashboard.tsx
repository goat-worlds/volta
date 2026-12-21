import { useStore } from "../../store/StoreContext";
import { LinkButton, StatCard } from "../../components/ui";
import { ArrowRight, CheckCircle, ClipboardCheck, Truck, Users } from "lucide-react";
import { Link } from "react-router-dom";
import { useLiveResource } from "../../store/useLiveResource";
import { attendVolta, type AdminRequestView } from "../../services/requests";
import { fmtPrice } from "../../components/ui";

export default function AdminDashboard() {
  // Le contrôle d'accès est porté par RequireRole autour de tout l'espace :
  // le refaire ici afficherait un second message, et seulement sur cette page.
  const { equipment, users, unreadNotifications } = useStore();
  // Ce qui attend VOLTA, tenu à jour à chaque synchronisation : le compte
  // monte à chaque nouvelle commande et descend dès qu'elle est traitée.
  const { data: demandes } = useLiveResource<AdminRequestView[]>("/admin/requests");
  const aTraiter = (demandes ?? []).filter(attendVolta);
  const commandesATraiter = aTraiter.filter((r) => r.pricing);
  const nonLues = unreadNotifications.length;

  const publishedCount = equipment.filter(
    (e) => e.status === "PUBLISHED",
  ).length;
  const pendingCount = equipment.filter(
    (e) => e.status === "SUBMITTED" || e.status === "PENDING_INSPECTION",
  ).length;
  const totalEquipment = equipment.length;

  const pendingEquipment = equipment
    .filter(
      (e) => e.status === "SUBMITTED" || e.status === "PENDING_INSPECTION",
    )
    .slice(0, 5);
  // Ce compte affichait 12 en dur : un chiffre faux sur un tableau de bord
  // décrédibilise tous les autres.
  const supplierCount = users.filter((u) => u.role === "SUPPLIER").length;

  return (
    <div>
      {/* À traiter, en premier : ce qui attend une décision de VOLTA. */}
      <section className="mb-8 rounded-xl border border-slate-200 bg-white p-5">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <h2 className="text-lg font-bold text-acier-900">À traiter</h2>
          <div className="flex flex-wrap gap-2 text-sm">
            <Link to="/admin/demandes" className="rounded-full bg-btp-50 px-3 py-1 font-semibold text-btp-700 ring-1 ring-btp-200">
              {commandesATraiter.length} commande{commandesATraiter.length > 1 ? "s" : ""} à traiter
            </Link>
            <Link to="/admin/demandes" className="rounded-full bg-slate-100 px-3 py-1 font-semibold text-slate-700">
              {aTraiter.length - commandesATraiter.length} demande{aTraiter.length - commandesATraiter.length > 1 ? "s" : ""} nouvelle{aTraiter.length - commandesATraiter.length > 1 ? "s" : ""}
            </Link>
            <Link to="/admin/notifications" className="rounded-full bg-slate-100 px-3 py-1 font-semibold text-slate-700">
              {nonLues} notification{nonLues > 1 ? "s" : ""} non lue{nonLues > 1 ? "s" : ""}
            </Link>
          </div>
        </div>
        {aTraiter.length === 0 ? (
          <p className="mt-3 text-sm text-slate-500">Rien en attente. Tout est traité.</p>
        ) : (
          <ul className="mt-3 divide-y divide-slate-100">
            {aTraiter.slice(0, 6).map((r) => (
              <li key={r.id}>
                <Link
                  to={`/admin/demandes?ref=${encodeURIComponent(r.reference)}`}
                  className="flex flex-wrap items-center justify-between gap-2 py-2 text-sm hover:text-btp-700"
                >
                  <span className="min-w-0">
                    <span className="font-mono text-xs font-semibold text-slate-500">{r.reference}</span>{" "}
                    <span className="font-medium text-acier-900">{r.subject}</span>
                  </span>
                  <span className="text-xs font-semibold text-slate-600">
                    {r.pricing
                      ? `${r.supplierDecision === "ACCEPTED" ? "Fournisseur OK — à valider" : "Nouvelle commande"} · ${fmtPrice(r.pricing.total)}`
                      : "Nouvelle demande"}
                  </span>
                </Link>
              </li>
            ))}
          </ul>
        )}
      </section>

      <div className="grid gap-4 md:grid-cols-4">
        {/* Les quatre tuiles portaient « icon={null} » : une pastille colorée
            vide à droite de chaque chiffre. Elles reprennent les icônes du
            métier et la teinte de l'espace. */}
        <StatCard icon={Truck} label="Équipements totaux" value={totalEquipment} />
        <StatCard
          icon={CheckCircle}
          label="Équipements publiés"
          value={publishedCount}
          accent="text-emerald-600"
        />
        <StatCard
          icon={ClipboardCheck}
          label="En attente de vérif."
          value={pendingCount}
          accent="text-amber-600"
        />
        <StatCard icon={Users} label="Fournisseurs inscrits" value={supplierCount} />
      </div>

      <section className="mt-8">
        <div className="mb-6 flex flex-wrap items-center justify-between gap-3">
          <h2 className="text-xl font-bold text-acier-900">
            Équipements en attente de vérification
          </h2>
          <LinkButton to="/admin/equipment" tone="secondary" size="sm">
            Voir tous les engins
            <ArrowRight size={14} />
          </LinkButton>
        </div>

        {pendingEquipment.length > 0 ? (
          <div className="rounded-xl border border-slate-200 bg-white overflow-hidden">
            <table className="w-full">
              <thead className="border-b border-slate-200 bg-slate-50">
                <tr>
                  <th className="px-6 py-3 text-left text-sm font-semibold text-slate-900">
                    Engin
                  </th>
                  <th className="px-6 py-3 text-left text-sm font-semibold text-slate-900">
                    Fournisseur
                  </th>
                  <th className="px-6 py-3 text-left text-sm font-semibold text-slate-900">
                    Statut
                  </th>
                  <th className="px-6 py-3 text-left text-sm font-semibold text-slate-900">
                    Action
                  </th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-200">
                {pendingEquipment.map((e) => (
                  <tr key={e.id} className="hover:bg-slate-50 transition">
                    <td className="px-6 py-4">
                      <div className="font-medium text-slate-900">{e.name}</div>
                      <div className="text-xs text-slate-500">{e.id}</div>
                    </td>
                    <td className="px-6 py-4 text-sm text-slate-600">
                      {e.supplierId}
                    </td>
                    <td className="px-6 py-4">
                      <span
                        className={`inline-flex items-center rounded-full px-3 py-1 text-xs font-semibold ${
                          e.status === "SUBMITTED"
                            ? "bg-yellow-100 text-yellow-800"
                            : "bg-orange-100 text-orange-800"
                        }`}
                      >
                        {e.status === "SUBMITTED"
                          ? "Soumis"
                          : "Inspection en cours"}
                      </span>
                    </td>
                    <td className="px-6 py-4">
                      <div className="flex gap-2">
                        <Link
                          to={`/admin/equipment`}
                          className="text-sm font-medium text-yellow-600 hover:text-yellow-700"
                        >
                          Vérifier
                        </Link>
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        ) : (
          <div className="rounded-xl border border-slate-200 bg-white p-8 text-center">
            <CheckCircle className="mx-auto h-12 w-12 text-green-600" />
            <p className="mt-3 font-medium text-slate-900">Tout est à jour!</p>
            <p className="mt-1 text-sm text-slate-600">
              Aucun équipement en attente de vérification.
            </p>
          </div>
        )}
      </section>

      <section className="mt-8 grid gap-6 md:grid-cols-2">
        <div className="rounded-xl border border-slate-200 bg-white p-6">
          <h3 className="font-bold text-slate-900">
            Équipements récemment publiés
          </h3>
          <div className="mt-4 space-y-3">
            {equipment
              .filter((e) => e.status === "PUBLISHED")
              .slice(0, 3)
              .map((e) => (
                <div key={e.id} className="border-t border-slate-200 pt-3">
                  <p className="font-medium text-slate-900">{e.name}</p>
                  <p className="text-xs text-slate-500">{e.location}</p>
                </div>
              ))}
          </div>
        </div>

        <div className="rounded-xl border border-slate-200 bg-white p-6">
          <h3 className="font-bold text-slate-900">
            Statistiques d'utilisation
          </h3>
          <div className="mt-4 space-y-4">
            <div className="flex items-center justify-between">
              <span className="text-sm text-slate-600">
                Taux de publication
              </span>
              <span className="font-bold text-slate-900">
                {totalEquipment > 0
                  ? Math.round((publishedCount / totalEquipment) * 100)
                  : 0}
                %
              </span>
            </div>
            <div className="h-2 rounded-full bg-slate-200">
              <div
                className="h-full rounded-full bg-yellow-400 transition"
                style={{
                  width: `${totalEquipment > 0 ? (publishedCount / totalEquipment) * 100 : 0}%`,
                }}
              />
            </div>
          </div>
        </div>
      </section>
    </div>
  );
}
