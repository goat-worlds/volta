import { useStore } from "../../store/StoreContext";
import { LinkButton, StatCard } from "../../components/ui";
import { ArrowRight, CheckCircle, ClipboardCheck, Truck, Users } from "lucide-react";
import { Link } from "react-router-dom";
import { useLiveResource } from "../../store/useLiveResource";
import { attendVolta, type AdminRequestView } from "../../services/requests";
import { fmtPrice } from "../../components/ui";
import GuideCards from "../../components/GuideCards";
import { CarteGraphique, Colonnes } from "../../components/charts/Graphiques";
import { aujourdhui, lignesStat, reculer, serie } from "../../lib/statistiques";
import { achatAttendVolta } from "../../services/market";
import type { PurchaseRequest, SaleListing } from "../../store/types";

export default function AdminDashboard() {
  // Le contrôle d'accès est porté par RequireRole autour de tout l'espace :
  // le refaire ici afficherait un second message, et seulement sur cette page.
  const { equipment, users } = useStore();
  // Ce qui attend VOLTA, tenu à jour à chaque synchronisation : le compte
  // monte à chaque nouvelle commande et descend dès qu'elle est traitée.
  const { data: demandes } = useLiveResource<AdminRequestView[]>("/admin/requests");
  const { data: achats } = useLiveResource<PurchaseRequest[]>("/market/requests");
  const { data: annonces } = useLiveResource<SaleListing[]>("/market/listings/mine");
  const achatsATraiter = (achats ?? []).filter(achatAttendVolta);
  const annoncesAExaminer = (annonces ?? []).filter((l) => l.status === "SUBMITTED");
  // Les trente derniers jours ; le détail est dans Statistiques.
  const lignes = lignesStat(demandes ?? [], achats ?? []);
  const debut = reculer(aujourdhui(), 29);
  const recues = serie(lignes, debut, aujourdhui(), () => 1);
  const montants = serie(lignes, debut, aujourdhui(), (l) => l.montant);
  const aTraiter = (demandes ?? []).filter(attendVolta);
  const commandesATraiter = aTraiter.filter((r) => r.pricing);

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
      <GuideCards role="ADMIN" />
      {/* À traiter, en premier : ce qui attend une décision de VOLTA. */}
      <section className="mb-8 rounded-xl border border-slate-200 bg-white p-5">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <h2 className="text-lg font-bold text-acier-900">À traiter</h2>
          <p className="text-sm font-semibold text-slate-600">
            {commandesATraiter.length} commande{commandesATraiter.length > 1 ? "s" : ""} ·{" "}
            {aTraiter.length - commandesATraiter.length} nouvelle{aTraiter.length - commandesATraiter.length > 1 ? "s" : ""} demande{aTraiter.length - commandesATraiter.length > 1 ? "s" : ""}
          </p>
        </div>
        {achatsATraiter.length + annoncesAExaminer.length > 0 && (
          <Link to="/admin/market" className="mt-3 flex items-center justify-between gap-2 rounded-lg bg-amber-50 px-3 py-2 text-sm font-semibold text-amber-900 hover:bg-amber-100">
            <span>
              Volta Market : {achatsATraiter.length} achat{achatsATraiter.length > 1 ? "s" : ""} à suivre ·{" "}
              {annoncesAExaminer.length} annonce{annoncesAExaminer.length > 1 ? "s" : ""} à examiner
            </span>
            <ArrowRight size={14} />
          </Link>
        )}
        {aTraiter.length === 0 && achatsATraiter.length + annoncesAExaminer.length > 0 ? null : aTraiter.length === 0 ? (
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

      <div className="grid grid-cols-2 gap-3 md:gap-4 lg:grid-cols-4">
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
        <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
          <h2 className="text-xl font-bold text-acier-900">Activité des 30 derniers jours</h2>
          <LinkButton to="/admin/statistiques" tone="secondary" size="sm">
            Toutes les statistiques
            <ArrowRight size={14} />
          </LinkButton>
        </div>
        <div className="grid gap-5 lg:grid-cols-2">
          <CarteGraphique titre="Demandes reçues" unite="Demandes" lignes={recues.map((p) => ({ nom: p.long, valeur: p.valeur }))}>
            <Colonnes points={recues} unite={(n) => `${n} demande${n > 1 ? "s" : ""}`} />
          </CarteGraphique>
          <CarteGraphique titre="Montant commandé, en FCFA" unite="FCFA" lignes={montants.map((p) => ({ nom: p.long, valeur: p.valeur }))}>
            <Colonnes points={montants} unite={fmtPrice} />
          </CarteGraphique>
        </div>
      </section>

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
            <table className="volta-table w-full">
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
                    <td data-label="Engin" className="px-6 py-4">
                      <div className="font-medium text-slate-900">{e.name}</div>
                      <div className="text-xs text-slate-500">{e.reference}</div>
                    </td>
                    <td data-label="Fournisseur" className="px-6 py-4 text-sm text-slate-600">
                      {users.find((u) => u.id === e.supplierId)?.company || users.find((u) => u.id === e.supplierId)?.name || "—"}
                    </td>
                    <td data-label="Statut" className="px-6 py-4">
                      <span
                        className={`inline-flex items-center rounded-full px-3 py-1 text-xs font-semibold ${
                          e.status === "SUBMITTED"
                            ? "bg-yellow-100 text-yellow-800"
                            : "bg-orange-100 text-orange-800"
                        }`}
                      >
                        {e.status === "SUBMITTED"
                          ? "Soumis"
                          : "À inspecter"}
                      </span>
                    </td>
                    <td data-label="Action" className="px-6 py-4">
                      <div className="flex gap-2">
                        <Link
                          to={`/admin/equipment?engin=${encodeURIComponent(e.id)}`}
                          className="text-sm font-semibold text-indigo-700 hover:underline"
                        >
                          Ouvrir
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
            <p className="mt-3 font-medium text-slate-900">Tout est à jour</p>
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
            Part du parc en ligne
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
                className="h-full rounded-full bg-indigo-500 transition"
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
