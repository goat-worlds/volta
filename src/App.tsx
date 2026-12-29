import { Suspense, lazy } from 'react'
import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom'
import { StoreProvider } from './store/StoreContext'
import { ToastProvider } from './components/feedback/Toaster'
import { AdminLayout, ClientLayout, PublicLayout, SupplierLayout, TechnicalLayout } from './components/Layouts'
import Home from './pages/public/Home'
import ScrollManager from './components/ScrollManager'
import AnalyticsRouteTracker from './components/AnalyticsRouteTracker'
import ConsentBanner from './components/ConsentBanner'

/**
 * Découpage du bundle par page.
 *
 * Avant ce fichier, les 47 pages (admin, client, fournisseur, technicien,
 * public) étaient importées de façon statique : un visiteur qui ne consultait
 * que la vitrine publique téléchargeait aussi le code des quatre espaces
 * privés, dans un seul fichier JS de 600 Ko. `lazy()` fait de chaque page un
 * fichier à part, chargé au moment où la route est atteinte — pas avant.
 *
 * `Home` reste importée normalement : c'est la première page vue par la
 * plupart des visiteurs, la charger en différé retarderait l'affichage
 * qu'elle doit au contraire accélérer.
 */
const Catalogue = lazy(() => import('./pages/public/Catalogue'))
const EquipmentDetail = lazy(() => import('./pages/public/EquipmentDetail'))
const Login = lazy(() => import('./pages/public/Login'))
const Register = lazy(() => import('./pages/public/Register'))
const VerifyEmail = lazy(() => import('./pages/public/VerifyEmail'))
const ForgotPassword = lazy(() => import('./pages/public/ForgotPassword'))
const Collaborons = lazy(() => import('./pages/public/Collaborons'))
const RequestTracking = lazy(() => import('./pages/public/RequestTracking'))
const Market = lazy(() => import('./pages/public/Market'))
const MarketListing = lazy(() => import('./pages/public/MarketListing'))
const Recruitment = lazy(() => import('./pages/public/Recruitment'))
const JourneyPage = lazy(() => import('./pages/journeys/JourneyPage'))
const ClientPurchases = lazy(() => import('./pages/client/ClientPurchases'))

const ClientDashboard = lazy(() => import('./pages/client/ClientDashboard'))
const ClientQuoteRequests = lazy(() => import('./pages/client/ClientQuoteRequests'))
const ClientNewQuoteRequest = lazy(() => import('./pages/client/ClientNewQuoteRequest'))
const ClientFavorites = lazy(() => import('./pages/client/ClientFavorites'))
const ClientContract = lazy(() => import('./pages/client/ClientContract'))

const AncienneReservation = lazy(() => import('./pages/admin/AncienneReservation'))
const ProposerEngin = lazy(() => import('./pages/public/ProposerEngin'))
const SupplierDashboard = lazy(() => import('./pages/supplier/SupplierDashboard'))
const SupplierEquipment = lazy(() => import('./pages/supplier/SupplierEquipment'))
const SupplierEquipmentNew = lazy(() => import('./pages/supplier/SupplierEquipmentNew'))
const SupplierQuoteRequests = lazy(() => import('./pages/supplier/SupplierQuoteRequests'))
const SupplierListings = lazy(() => import('./pages/supplier/SupplierListings'))
const SupplierDossier = lazy(() => import('./pages/supplier/SupplierDossier'))

const AdminDashboard = lazy(() => import('./pages/admin/AdminDashboard'))
const AdminEquipment = lazy(() => import('./pages/admin/AdminEquipment'))
const AdminInspections = lazy(() => import('./pages/admin/AdminInspections'))
const AdminSubmissions = lazy(() => import('./pages/admin/AdminSubmissions'))
const AdminUsers = lazy(() => import('./pages/admin/AdminUsers'))
const AdminCommercial = lazy(() => import('./pages/admin/AdminCommercial'))
const AdminStats = lazy(() => import('./pages/admin/AdminStats'))
const AdminAudit = lazy(() => import('./pages/admin/AdminAudit'))
const AdminMarket = lazy(() => import('./pages/admin/AdminMarket'))
const AdminCompanies = lazy(() => import('./pages/admin/AdminCompanies'))
const AdminCategories = lazy(() => import('./pages/admin/AdminCategories'))

const TechnicalDashboard = lazy(() => import('./pages/technical/TechnicalDashboard'))
const TechnicalMissions = lazy(() => import('./pages/technical/TechnicalMissions'))
const TechnicalInspection = lazy(() => import('./pages/technical/TechnicalInspection'))

const AccountPage = lazy(() => import('./pages/AccountPage'))
const NotificationsPage = lazy(() => import('./pages/NotificationsPage'))
const AnomaliesPage = lazy(() => import('./pages/AnomaliesPage'))
const NotFoundLazy = lazy(() => import('./pages/errors').then((m) => ({ default: m.NotFound })))

/** Le temps d'un chargement de page différée : discret, jamais un écran vide brut. */
function RouteFallback() {
  return (
    <div className="flex min-h-[40vh] items-center justify-center">
      <div className="h-8 w-8 animate-spin rounded-full border-2 border-slate-300 border-t-btp-500" />
    </div>
  )
}

export default function App() {
  return (
    // Les notifications sont montées au-dessus du magasin : c'est lui qui les
    // émet quand la synchronisation rapporte un changement.
    <ToastProvider>
      <StoreProvider>
        <BrowserRouter>
          <ScrollManager />
          <AnalyticsRouteTracker />
          <ConsentBanner />
          <Suspense fallback={<RouteFallback />}>
            <Routes>
              <Route element={<PublicLayout />}>
                <Route path="/" element={<Home />} />
                <Route path="/catalogue" element={<Catalogue />} />
                <Route path="/equipment/:id" element={<EquipmentDetail />} />
                <Route path="/connexion" element={<Login />} />
                <Route path="/inscription" element={<Register />} />
                <Route path="/inscription/code" element={<VerifyEmail />} />
                <Route path="/mot-de-passe-oublie" element={<ForgotPassword />} />

                {/* Les huit parcours de l'accueil. L'adresse est en français et
                    décrit l'intention : elle se dicte au téléphone et se retrouve
                    dans un historique de navigation. */}
                <Route path="/demande/location" element={<JourneyPage intent="RENT_EQUIPMENT" />} />
                <Route path="/demande/technicien" element={<JourneyPage intent="FIND_TECHNICIAN" />} />
                <Route path="/demande/maintenance" element={<JourneyPage intent="MAINTAIN_EQUIPMENT" />} />
                <Route path="/demande/formation" element={<JourneyPage intent="TRAIN_TEAM" />} />
                <Route path="/demande/base-vie" element={<JourneyPage intent="BUILD_BASE_LIFE" />} />
                <Route path="/demande/flotte" element={<JourneyPage intent="FLEET_NEED" />} />
                <Route path="/demande/pieces" element={<JourneyPage intent="BUY_PARTS" />} />
                {/* Volta Market : la vitrine d'abord, le formulaire libre pour
                    qui n'a pas trouvé. « demande » précède « :id ». */}
                <Route path="/market" element={<Market />} />
                <Route path="/market/demande" element={<JourneyPage intent="BUY_EQUIPMENT" />} />
                <Route path="/market/:id" element={<MarketListing />} />
                <Route path="/proposer-un-engin" element={<ProposerEngin />} />
                <Route path="/catalogue-entreprise" element={<JourneyPage intent="LIST_CATALOG" />} />
                <Route path="/gold" element={<JourneyPage intent="BECOME_GOLD" />} />
                <Route path="/accompagnement" element={<JourneyPage intent="GROW_SALES" />} />
                {/* Recrutement : la page dit les métiers et le processus avant
                    d'ouvrir le dépôt de CV. L'ancienne adresse reste servie. */}
                <Route path="/collaborons" element={<Collaborons />} />
                <Route path="/recrutement" element={<Recruitment />} />
                <Route path="/recrutement/candidature" element={<JourneyPage intent="JOIN_TECHNICAL_TEAM" />} />
                <Route path="/equipe-technique" element={<Navigate to="/recrutement" replace />} />

                <Route path="/suivi" element={<RequestTracking />} />

                {/* Toute adresse inconnue tombe ici, dans la coque publique. */}
                <Route path="*" element={<NotFoundLazy />} />
              </Route>
              <Route element={<ClientLayout />}>
                <Route path="/client" element={<ClientDashboard />} />
                {/* Le catalogue et la fiche produit sont ceux du public : les
                    dupliquer ferait deux vues à maintenir pour un même contenu. */}
                <Route path="/client/catalogue" element={<Catalogue />} />
                <Route path="/client/equipment/:id" element={<EquipmentDetail />} />
                {/* La route « nouvelle » précède « :id », sinon elle serait
                    interprétée comme un identifiant de demande. */}
                <Route path="/client/demandes/nouvelle" element={<ClientNewQuoteRequest />} />
                <Route path="/client/demandes/:id" element={<Navigate to="/client/demandes" replace />} />
                <Route path="/client/demandes" element={<ClientQuoteRequests />} />
                <Route path="/client/devis" element={<Navigate to="/client/demandes" replace />} />
                <Route path="/client/locations" element={<Navigate to="/client/demandes" replace />} />
                <Route path="/client/favoris" element={<ClientFavorites />} />
                <Route path="/client/contrat" element={<ClientContract />} />
                <Route path="/client/notifications" element={<NotificationsPage />} />
                <Route path="/client/compte" element={<AccountPage />} />
                {/* Le Market est le même qu'en public, monté dans l'espace pour
                    garder la barre latérale. */}
                <Route path="/client/market" element={<Market />} />
                <Route path="/client/achats" element={<ClientPurchases />} />
                <Route path="/client/market/demande" element={<JourneyPage intent="BUY_EQUIPMENT" />} />
                <Route path="/client/market/:id" element={<MarketListing />} />
                <Route path="/client/acheter" element={<Navigate to="/client/market" replace />} />
                <Route path="/client/*" element={<NotFoundLazy />} />
              </Route>
              <Route element={<SupplierLayout />}>
                <Route path="/supplier" element={<SupplierDashboard />} />
                <Route path="/supplier/equipment" element={<SupplierEquipment />} />
                <Route path="/supplier/equipment/new" element={<SupplierEquipmentNew />} />
                <Route path="/supplier/demandes" element={<SupplierQuoteRequests />} />
                <Route path="/supplier/devis" element={<Navigate to="/supplier/demandes" replace />} />
                {/* Devis et réservations se lisent dans la demande. Les anciennes
                    adresses restent servies : des e-mails y mènent. */}
                <Route path="/supplier/locations" element={<Navigate to="/supplier/demandes" replace />} />
                <Route path="/supplier/requests" element={<Navigate to="/supplier/demandes" replace />} />
                <Route path="/supplier/anomalies" element={<AnomaliesPage />} />
                <Route path="/supplier/notifications" element={<NotificationsPage />} />
                <Route path="/supplier/compte" element={<AccountPage />} />
                <Route path="/supplier/vendre" element={<SupplierListings />} />
                {/* Le contrat se signe une fois ; la page reste
                    atteignable pour le relire. */}
                <Route path="/supplier/dossier" element={<SupplierDossier />} />
                <Route path="/supplier/contrat" element={<ClientContract />} />
                <Route path="/supplier/*" element={<NotFoundLazy />} />
              </Route>
              <Route element={<AdminLayout />}>
                <Route path="/admin" element={<AdminDashboard />} />
                <Route path="/admin/equipment" element={<AdminEquipment />} />
                <Route path="/admin/inspections" element={<AdminInspections />} />
                <Route path="/admin/reports" element={<Navigate to="/admin/inspections" replace />} />
                <Route path="/admin/requests" element={<AncienneReservation />} />
                <Route path="/admin/demandes" element={<AdminSubmissions />} />
                <Route path="/admin/anomalies" element={<AnomaliesPage />} />
                <Route path="/admin/commercial" element={<AdminCommercial />} />
                <Route path="/admin/market" element={<AdminMarket />} />
                <Route path="/admin/devis" element={<Navigate to="/admin/demandes" replace />} />
                <Route path="/admin/entreprises" element={<AdminCompanies />} />
                <Route path="/admin/categories" element={<AdminCategories />} />
                <Route path="/admin/users" element={<AdminUsers />} />
                <Route path="/admin/statistiques" element={<AdminStats />} />
                <Route path="/admin/audit" element={<AdminAudit />} />
                <Route path="/admin/notifications" element={<NotificationsPage />} />
                <Route path="/admin/compte" element={<AccountPage />} />
                <Route path="/admin/*" element={<NotFoundLazy />} />
              </Route>
              <Route element={<TechnicalLayout />}>
                <Route path="/technical" element={<TechnicalDashboard />} />
                <Route path="/technical/missions" element={<TechnicalMissions />} />
                <Route path="/technical/inspection/:id" element={<TechnicalInspection />} />
                <Route path="/technical/anomalies" element={<AnomaliesPage />} />
                <Route path="/technical/notifications" element={<NotificationsPage />} />
                <Route path="/technical/compte" element={<AccountPage />} />
                <Route path="/technical/*" element={<NotFoundLazy />} />
              </Route>
            </Routes>
          </Suspense>
        </BrowserRouter>
      </StoreProvider>
    </ToastProvider>
  )
}
